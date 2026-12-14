package com.darvybm.mockupapi.portability;

import com.darvybm.mockupapi.dto.request.ExportRequest;
import com.darvybm.mockupapi.dto.request.ExportRequest.ExportPiece;
import com.darvybm.mockupapi.dto.request.ImportRequest;
import com.darvybm.mockupapi.dto.request.ProjectRequest;
import com.darvybm.mockupapi.dto.request.ProjectSettingsRequest;
import com.darvybm.mockupapi.dto.response.ExportResponse;
import com.darvybm.mockupapi.dto.response.ImportItem;
import com.darvybm.mockupapi.dto.response.ImportResponse;
import com.darvybm.mockupapi.dto.response.PortableWarning;
import com.darvybm.mockupapi.dto.response.ProjectResponse;
import com.darvybm.mockupapi.dto.response.StreamDetailResponse;
import com.darvybm.mockupapi.dto.response.StreamSummaryResponse;
import com.darvybm.mockupapi.exception.ResourceNotFoundException;
import com.darvybm.mockupapi.model.entity.Project;
import com.darvybm.mockupapi.model.entity.User;
import com.darvybm.mockupapi.model.enums.ImportAction;
import com.darvybm.mockupapi.model.enums.PortableFormat;
import com.darvybm.mockupapi.model.enums.PortableKind;
import com.darvybm.mockupapi.model.enums.PortableStandard;
import com.darvybm.mockupapi.model.enums.PortableWarningCode;
import com.darvybm.mockupapi.model.enums.ProjectColor;
import com.darvybm.mockupapi.portability.PortableText.Read;
import com.darvybm.mockupapi.portability.ProjectExporter.Exported;
import com.darvybm.mockupapi.portability.ProjectExporter.Session;
import com.darvybm.mockupapi.portability.ProjectImporter.Planned;
import com.darvybm.mockupapi.repository.ProjectRepository;
import com.darvybm.mockupapi.service.ProjectService;
import com.darvybm.mockupapi.service.StreamService;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Export and import of MockupAPI documents (see {@link PortableDocument}): a piece, several, or a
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
    ObjectNode document = mapper.createObjectNode();
    document.put("mockupapi", PortableDocument.VERSION);
    String name;
    if (request.items() == null) {
      whole(document, session, exporter.all(session));
      name = project.getName();
    } else {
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
        document.setAll(pieces.getFirst().item());
        name = pieces.getFirst().name();
      } else {
        whole(document, session, pieces.stream().map(Exported::item).toList());
        name = project.getName();
      }
    }
    return new ExportResponse(
        PortableText.fileName(name, format, "mockupapi"),
        text.write(document, format),
        List.copyOf(session.warnings));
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

  /** Reads a document of MockupAPI or AsyncAPI, failing with every problem of its envelope. */
  private record Parsed(PortableFormat format, PortableDocument document) {}

  private Parsed parse(String content) {
    Read read = text.read(content);
    JsonNode tree = read.tree();
    PortableDocument document =
        AsyncApi.isAsyncApi(tree) ? asyncApi.streams(tree) : PortableDocument.of(tree);
    return new Parsed(read.format(), document);
  }

  /** Into a project that exists: each piece created, copied, replaced or left out. */
  public ImportResponse importInto(UUID projectId, ImportRequest request, User owner) {
    projectService.getOwnedProject(projectId, owner);
    Parsed parsed = parse(request.content());
    PortableDocument document = parsed.document();
    Map<String, ImportAction> actions = request.actions();
    List<Planned> planned = importer.plan(projectId, document.pieces(), actions);
    List<PortableWarning> warnings = new ArrayList<>();
    boolean settings = document.project() != null && document.project().path("settings").isObject();
    ImportAction settingsAction =
        actions.get(SETTINGS_KEY) == ImportAction.REPLACE
            ? ImportAction.REPLACE
            : ImportAction.SKIP;
    String settingsRef = null;
    if (!request.preview()) {
      if (settings && settingsAction == ImportAction.REPLACE) {
        settingsRef =
            applySettings(projectId, document.project(), owner, warnings)
                ? PortableDocument.text(document.project(), "name")
                : null;
      }
      importer.apply(projectId, owner, planned, warnings);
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
        document.project() == null ? null : PortableDocument.text(document.project(), "name"),
        items,
        warnings,
        null);
  }

  /** Into a new project, named after the document's: every piece is created. */
  public ImportResponse importProject(ImportRequest request, User owner) {
    Parsed parsed = parse(request.content());
    PortableDocument document = parsed.document();
    ObjectNode spec = document.project();
    String projectName =
        spec != null ? PortableDocument.text(spec, "name") : document.pieces().getFirst().name();
    if (request.preview()) {
      List<ImportItem> items =
          document.ordered().stream()
              .map(piece ->
                  new ImportItem(
                      piece.key(),
                      piece.kind(),
                      piece.name(),
                      piece.ref(),
                      false,
                      request.actions().get(piece.key()) == ImportAction.SKIP
                          ? ImportAction.SKIP
                          : ImportAction.CREATE,
                      null,
                      null))
              .toList();
      return new ImportResponse(parsed.format(), projectName, items, List.of(), null);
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
    List<PortableWarning> warnings = new ArrayList<>();
    if (spec != null && spec.path("settings").isObject()) {
      applySettings(created.id(), spec, owner, warnings);
    }
    List<Planned> planned = importer.plan(created.id(), document.pieces(), request.actions());
    importer.apply(created.id(), owner, planned, warnings);
    return new ImportResponse(
        parsed.format(),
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
