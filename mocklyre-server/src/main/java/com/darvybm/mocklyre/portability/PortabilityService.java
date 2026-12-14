package com.darvybm.mocklyre.portability;

import com.darvybm.mocklyre.dto.request.ExportRequest;
import com.darvybm.mocklyre.dto.request.ExportRequest.ExportPiece;
import com.darvybm.mocklyre.dto.request.ImportRequest;
import com.darvybm.mocklyre.dto.request.ProjectRequest;
import com.darvybm.mocklyre.dto.request.ProjectSettingsRequest;
import com.darvybm.mocklyre.dto.response.ExportResponse;
import com.darvybm.mocklyre.dto.response.ImportItem;
import com.darvybm.mocklyre.dto.response.ImportResponse;
import com.darvybm.mocklyre.dto.response.PortableWarning;
import com.darvybm.mocklyre.dto.response.ProjectResponse;
import com.darvybm.mocklyre.dto.response.StreamDetailResponse;
import com.darvybm.mocklyre.dto.response.StreamSummaryResponse;
import com.darvybm.mocklyre.exception.InvalidFieldsException;
import com.darvybm.mocklyre.exception.ResourceNotFoundException;
import com.darvybm.mocklyre.model.entity.Project;
import com.darvybm.mocklyre.model.entity.User;
import com.darvybm.mocklyre.model.enums.ImportAction;
import com.darvybm.mocklyre.model.enums.ImportSource;
import com.darvybm.mocklyre.model.enums.PortableFormat;
import com.darvybm.mocklyre.model.enums.PortableKind;
import com.darvybm.mocklyre.model.enums.PortableStandard;
import com.darvybm.mocklyre.model.enums.PortableWarningCode;
import com.darvybm.mocklyre.model.enums.ProjectColor;
import com.darvybm.mocklyre.portability.PortableText.Read;
import com.darvybm.mocklyre.portability.ProjectExporter.Exported;
import com.darvybm.mocklyre.portability.ProjectExporter.Session;
import com.darvybm.mocklyre.portability.ProjectImporter.Planned;
import com.darvybm.mocklyre.repository.ProjectRepository;
import com.darvybm.mocklyre.service.ProjectService;
import com.darvybm.mocklyre.service.StreamService;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Export and import of Mocklyre documents (see {@link PortableDocument}): a piece, several, or a
 * whole project, as JSON or YAML; streams also as AsyncAPI 3.0. Importing goes piece by piece
 * through the same services as the screens, after an optional preview that changes nothing.
 */
@Service
@RequiredArgsConstructor
public class PortabilityService {

  /** The project's settings, as one more piece of an import: replaced or left as they are. */
  static final String SETTINGS_KEY = "project:settings";

  private final ProjectService projectService;
  private final ProjectRepository projects;
  private final StreamService streamService;
  private final ProjectExporter exporter;
  private final ProjectImporter importer;
  private final AsyncApi asyncApi;
  private final OpenApiImport openApi;
  private final PostmanImport postman;
  private final CurlImport curl;
  private final PortableText text;
  private final JsonMapper mapper;

  // ------------------------------------------------------------------ export

  @Transactional(readOnly = true)
  public ExportResponse export(
      UUID projectId, ExportRequest request, User owner, AsyncApi.Server server) {
    Project project = projectService.getOwnedProject(projectId, owner);
    PortableFormat format = request.format();
    if (request.standard() == PortableStandard.ASYNCAPI) {
      AsyncApi.Server mock =
          new AsyncApi.Server(server.host(), "/m/" + project.getPublicId(), server.secure());
      return asyncApiExport(project, request.items(), format, owner, mock);
    }
    Session session = exporter.session(project, owner, request.records());
    Built built = build(session, request);
    return new ExportResponse(
        PortableText.fileName(built.name(), format, "mocklyre"),
        text.write(built.document(), format),
        List.copyOf(session.warnings));
  }

  /**
   * The same document written straight to a stream, for files with many records: the records are
   * read from the database and written a chunk at a time as the document reaches them, so memory
   * stays the same whatever their number. The file name is given before the first byte is written.
   */
  @Transactional(readOnly = true)
  public void exportFile(
      UUID projectId,
      ExportRequest request,
      User owner,
      AsyncApi.Server server,
      Consumer<String> fileName,
      OutputStream out)
      throws IOException {
    Project project = projectService.getOwnedProject(projectId, owner);
    if (request.standard() == PortableStandard.ASYNCAPI) {
      // Streams carry no records: the document is small.
      ExportResponse small = export(projectId, request, owner, server);
      fileName.accept(small.filename());
      out.write(small.content().getBytes(StandardCharsets.UTF_8));
      return;
    }
    Session session = exporter.session(project, owner, request.records());
    session.streamRecords();
    Built built = build(session, request);
    fileName.accept(PortableText.fileName(built.name(), request.format(), "mocklyre"));
    text.write(built.document(), request.format(), out, session.tails);
  }

  /** A Mocklyre document and the name of its file. */
  private record Built(ObjectNode document, String name) {}

  private Built build(Session session, ExportRequest request) {
    ObjectNode document = mapper.createObjectNode();
    document.put("mocklyre", PortableDocument.VERSION);
    if (request.items() == null) {
      whole(document, session, exporter.all(session));
      return new Built(document, session.project.getName());
    }
    List<Exported> pieces = new ArrayList<>();
    for (ExportPiece wanted : request.items()) {
      pieces.add(
          exporter
              .piece(session, wanted.kind(), wanted.id())
              .orElseThrow(() -> ResourceNotFoundException.of("Piece", wanted.id())));
    }
    if (pieces.isEmpty()) {
      throw ResourceNotFoundException.of("Piece", "none");
    }
    if (pieces.size() == 1) {
      ObjectNode item = pieces.getFirst().item();
      document.setAll(item);
      // The piece is the document now: what was to be written at its end follows it.
      Consumer<tools.jackson.core.JsonGenerator> tail = session.tails.remove(item);
      if (tail != null) {
        session.tails.put(document, tail);
      }
      return new Built(document, pieces.getFirst().name());
    }
    whole(document, session, pieces.stream().map(Exported::item).toList());
    return new Built(document, session.project.getName());
  }

  private void whole(ObjectNode document, Session session, List<ObjectNode> items) {
    document.put("kind", PortableKind.PROJECT.key());
    document.set("spec", exporter.projectSpec(session));
    ArrayNode list = document.putArray("items");
    items.forEach(list::add);
  }

  /** The project's streams, or those among the pieces, as an AsyncAPI 3.0 document. */
  private ExportResponse asyncApiExport(
      Project project,
      @Nullable List<ExportPiece> items,
      PortableFormat format,
      User owner,
      AsyncApi.Server server) {
    Set<UUID> wanted =
        items == null
            ? null
            : new HashSet<>(
                items.stream()
                    .filter(item -> item.kind() == PortableKind.STREAM)
                    .map(ExportPiece::id)
                    .toList());
    List<AsyncApi.Stream> streams =
        streamService.list(project.getId(), owner).stream()
            .map(StreamSummaryResponse::id)
            .filter(id -> wanted == null || wanted.contains(id))
            .map(id -> streamService.get(project.getId(), id, owner))
            .map(PortabilityService::asyncStream)
            .toList();
    if (streams.isEmpty()) {
      throw ResourceNotFoundException.of("Stream", "none");
    }
    ObjectNode document =
        asyncApi.document(project.getName(), project.getDescription(), server, streams);
    String name = streams.size() == 1 ? streams.getFirst().name() : project.getName();
    return new ExportResponse(
        PortableText.fileName(name, format, "asyncapi"), text.write(document, format), List.of());
  }

  private static AsyncApi.Stream asyncStream(StreamDetailResponse stream) {
    return new AsyncApi.Stream(
        stream.name(),
        stream.path(),
        stream.channel(),
        stream.fields(),
        stream.sample(),
        stream.eventsPerMinute());
  }

  // ------------------------------------------------------------------ import

  /**
   * A document read and, when it is of another format, translated: the pieces it holds and what had
   * no place in them.
   */
  private record Parsed(
      PortableFormat format,
      ImportSource source,
      PortableDocument document,
      List<PortableWarning> warnings) {}

  private Parsed parse(String content) {
    return parse(content, null);
  }

  /** {@code response} is the body of the endpoints of a cURL command; null for {}. */
  private Parsed parse(String content, @Nullable String response) {
    if (CurlImport.isCurl(content)) {
      Translated translated = curl.translate(content, response);
      if (translated.document().pieces().isEmpty()) {
        throw InvalidFieldsException.of("content", "has no cURL command with a URL");
      }
      return new Parsed(
          PortableFormat.JSON, ImportSource.CURL, translated.document(), translated.warnings());
    }
    return parsed(text.read(content));
  }

  /** A file, read as it arrives: the records go to the spools (see RecordSpools). */
  private Parsed parse(InputStream file, RecordSpools spools) {
    return parsed(text.readFile(file, spools));
  }

  /** Told apart by content: AsyncAPI, OpenAPI or Swagger, Postman, or Mocklyre's own. */
  private Parsed parsed(Read read) {
    JsonNode tree = read.tree();
    if (AsyncApi.isAsyncApi(tree)) {
      return new Parsed(read.format(), ImportSource.ASYNCAPI, asyncApi.streams(tree), List.of());
    }
    Translated translated = null;
    ImportSource source = ImportSource.MOCKLYRE;
    if (OpenApiImport.isOpenApi(tree)) {
      translated = openApi.translate(tree);
      source = OpenApiImport.isSwagger(tree) ? ImportSource.SWAGGER : ImportSource.OPENAPI;
    } else if (PostmanImport.isPostman(tree)) {
      translated = postman.translate(tree);
      source = ImportSource.POSTMAN;
    }
    if (translated == null) {
      return new Parsed(read.format(), source, PortableDocument.of(tree), List.of());
    }
    if (translated.document().pieces().isEmpty()) {
      throw InvalidFieldsException.of("document", "has no operation Mocklyre can serve");
    }
    return new Parsed(read.format(), source, translated.document(), translated.warnings());
  }

  /** Into a project that exists: each piece created, copied, replaced or left out. */
  public ImportResponse importInto(UUID projectId, ImportRequest request, User owner) {
    projectService.getOwnedProject(projectId, owner);
    try (RecordSpools spools = RecordSpools.none(mapper)) {
      return importInto(
          projectId,
          parse(request.content(), request.response()),
          spools,
          request.preview(),
          request.actions(),
          owner);
    }
  }

  /**
   * The same from a file sent as it is, for documents with many records: they stream from the file
   * to temporary files while it is read, and from there to the database, never all in memory. The
   * temporary files go when the import ends.
   */
  public ImportResponse importFileInto(
      UUID projectId,
      InputStream file,
      boolean preview,
      Map<String, ImportAction> actions,
      User owner) {
    projectService.getOwnedProject(projectId, owner);
    try (RecordSpools spools = new RecordSpools(mapper)) {
      return importInto(projectId, parse(file, spools), spools, preview, actions, owner);
    }
  }

  private ImportResponse importInto(
      UUID projectId,
      Parsed parsed,
      RecordSpools spools,
      boolean preview,
      Map<String, ImportAction> actions,
      User owner) {
    PortableDocument document = parsed.document();
    List<Planned> planned = importer.plan(projectId, document.pieces(), actions);
    List<PortableWarning> warnings = new ArrayList<>(parsed.warnings());
    boolean settings = document.project() != null && document.project().path("settings").isObject();
    ImportAction settingsAction =
        actions.get(SETTINGS_KEY) == ImportAction.REPLACE
            ? ImportAction.REPLACE
            : ImportAction.SKIP;
    String settingsRef = null;
    if (!preview) {
      if (settings && settingsAction == ImportAction.REPLACE) {
        settingsRef =
            applySettings(projectId, document.project(), owner, warnings)
                ? PortableDocument.text(document.project(), "name")
                : null;
      }
      importer.apply(projectId, owner, planned, warnings, spools);
    }
    List<ImportItem> items = new ArrayList<>();
    if (settings) {
      String name = PortableDocument.text(document.project(), "name");
      items.add(
          new ImportItem(
              SETTINGS_KEY,
              PortableKind.PROJECT,
              name,
              name,
              true,
              settingsAction,
              settingsRef,
              null));
    }
    planned.stream().map(Planned::item).forEach(items::add);
    return new ImportResponse(
        parsed.format(),
        parsed.source(),
        document.project() == null ? null : PortableDocument.text(document.project(), "name"),
        items,
        warnings,
        null);
  }

  /** Into a new project, named after the document's: every piece is created. */
  public ImportResponse importProject(ImportRequest request, User owner) {
    try (RecordSpools spools = RecordSpools.none(mapper)) {
      return importProject(
          parse(request.content(), request.response()),
          spools,
          request.preview(),
          request.actions(),
          owner);
    }
  }

  /** The same from a file sent as it is (see {@link #importFileInto}). */
  public ImportResponse importFileProject(
      InputStream file, boolean preview, Map<String, ImportAction> actions, User owner) {
    try (RecordSpools spools = new RecordSpools(mapper)) {
      return importProject(parse(file, spools), spools, preview, actions, owner);
    }
  }

  private ImportResponse importProject(
      Parsed parsed,
      RecordSpools spools,
      boolean preview,
      Map<String, ImportAction> actions,
      User owner) {
    PortableDocument document = parsed.document();
    ObjectNode spec = document.project();
    String projectName =
        spec != null ? PortableDocument.text(spec, "name") : document.pieces().getFirst().name();
    if (preview) {
      List<ImportItem> items =
          document.ordered().stream()
              .map(piece ->
                  new ImportItem(
                      piece.key(),
                      piece.kind(),
                      piece.name(),
                      piece.ref(),
                      false,
                      actions.get(piece.key()) == ImportAction.SKIP
                          ? ImportAction.SKIP
                          : ImportAction.CREATE,
                      null,
                      null))
              .toList();
      return new ImportResponse(
          parsed.format(), parsed.source(), projectName, items, parsed.warnings(), null);
    }
    String finalName = freeName(projectName, owner);
    ProjectResponse created =
        projectService.create(
            new ProjectRequest(
                finalName,
                spec == null ? null : optionalText(spec, "description"),
                spec == null ? null : colorOf(spec),
                spec == null ? null : optionalText(spec, "icon")),
            owner);
    List<PortableWarning> warnings = new ArrayList<>(parsed.warnings());
    if (spec != null && spec.path("settings").isObject()) {
      applySettings(created.id(), spec, owner, warnings);
    }
    List<Planned> planned = importer.plan(created.id(), document.pieces(), actions);
    importer.apply(created.id(), owner, planned, warnings, spools);
    return new ImportResponse(
        parsed.format(),
        parsed.source(),
        finalName,
        planned.stream().map(Planned::item).toList(),
        warnings,
        created.id());
  }

  /** A project name its owner has not used yet: "Pokédex" gives "Pokédex (2)". */
  private String freeName(String name, User owner) {
    Set<String> taken = new HashSet<>();
    projects
        .findAllByOwnerId(owner.getId())
        .forEach(project -> taken.add(project.getName().toLowerCase(Locale.ROOT)));
    String candidate = name;
    for (int n = 2; taken.contains(candidate.toLowerCase(Locale.ROOT)); n++) {
      candidate = name + " (" + n + ")";
    }
    return candidate;
  }

  /** Applies the document's settings; when they cannot be, says why and goes on. */
  private boolean applySettings(
      UUID projectId, ObjectNode spec, User owner, List<PortableWarning> warnings) {
    try {
      projectService.updateSettings(
          projectId, importer.read(spec.get("settings"), ProjectSettingsRequest.class), owner);
      return true;
    } catch (RuntimeException e) {
      warnings.add(
          new PortableWarning(
              PortableWarningCode.PROJECT_SETTINGS, "project", ProjectImporter.reason(e)));
      return false;
    }
  }

  private static @Nullable String optionalText(JsonNode node, String key) {
    String value = PortableDocument.text(node, key);
    return value.isEmpty() ? null : value;
  }

  /** The project's color; an unknown one is left out, so the console derives it. */
  private static @Nullable ProjectColor colorOf(JsonNode spec) {
    String color = PortableDocument.text(spec, "color");
    return Arrays.stream(ProjectColor.values())
        .filter(candidate -> candidate.name().equals(color))
        .findFirst()
        .orElse(null);
  }
}
