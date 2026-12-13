package com.darvybm.mockupapi.controller.api;

import com.darvybm.mockupapi.dto.request.ExportRequest;
import com.darvybm.mockupapi.dto.request.ImportOptions;
import com.darvybm.mockupapi.dto.request.ImportRequest;
import com.darvybm.mockupapi.dto.response.ExportResponse;
import com.darvybm.mockupapi.dto.response.ImportResponse;
import com.darvybm.mockupapi.portability.AsyncApi;
import com.darvybm.mockupapi.portability.PortabilityService;
import com.darvybm.mockupapi.security.CurrentUserProvider;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import java.io.IOException;
import java.io.InputStream;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@Tag(name = "Import and export", description = "A project or its pieces as MockupAPI documents")
@RestController
@RequiredArgsConstructor
public class PortabilityApiController {

  private final PortabilityService portabilityService;
  private final CurrentUserProvider currentUser;

  @Operation(
      summary = "Export a project or some of its pieces",
      description =
          "As a MockupAPI document in JSON or YAML: one piece alone, several or the whole project"
              + " together. Pieces point to each other by path or name and secrets are left out;"
              + " the warnings tell what the document could not carry. With ASYNCAPI, the streams"
              + " as an AsyncAPI 3.0 document.")
  @ProblemResponses({400, 404})
  @PostMapping("/api/projects/{projectId}/export")
  public ExportResponse exportProject(
      @PathVariable UUID projectId,
      @Valid @RequestBody ExportRequest request,
      HttpServletRequest http) {
    return portabilityService.export(
        projectId, request, currentUser.getCurrentUser(), caller(http));
  }

  @Operation(
      summary = "Import a document into a project",
      description =
          "A MockupAPI or AsyncAPI document, JSON or YAML. A piece whose path or name the project"
              + " already uses is copied unless the actions say to replace it or leave it out. With"
              + " preview, nothing changes: the answer tells what would happen. A piece that"
              + " cannot be imported carries its reason and the rest goes on.")
  @ProblemResponses({400, 404})
  @PostMapping("/api/projects/{projectId}/import")
  public ImportResponse importIntoProject(
      @PathVariable UUID projectId, @Valid @RequestBody ImportRequest request) {
    return portabilityService.importInto(projectId, request, currentUser.getCurrentUser());
  }

  @Operation(
      summary = "Import a document as a new project",
      description =
          "Creates a project named after the document's, with a number when the name is taken,"
              + " and every piece in it. With preview, nothing changes.")
  @ProblemResponses({400, 403, 409})
  @PostMapping("/api/projects/import")
  public ImportResponse importProject(@Valid @RequestBody ImportRequest request) {
    return portabilityService.importProject(request, currentUser.getCurrentUser());
  }

  @Operation(
      summary = "Export a project or some of its pieces as a file",
      description =
          "The same document as export, sent as a file that is written as it is read: records go"
              + " from the database to the file a chunk at a time, so a project with many records"
              + " exports with little memory. The file name comes in Content-Disposition; ask"
              + " export (without records) for the warnings.")
  @ApiResponse(
      responseCode = "200",
      description = "The document file",
      content = @Content(mediaType = MediaType.APPLICATION_OCTET_STREAM_VALUE))
  @ProblemResponses({400, 404})
  @PostMapping("/api/projects/{projectId}/export/file")
  public void exportProjectFile(
      @PathVariable UUID projectId,
      @Valid @RequestBody ExportRequest request,
      HttpServletRequest http,
      HttpServletResponse response)
      throws IOException {
    portabilityService.exportFile(
        projectId,
        request,
        currentUser.getCurrentUser(),
        caller(http),
        name -> {
          response.setContentType(MediaType.APPLICATION_OCTET_STREAM_VALUE);
          response.setHeader(
              HttpHeaders.CONTENT_DISPOSITION,
              ContentDisposition.attachment().filename(name).build().toString());
        },
        response.getOutputStream());
  }

  @Operation(
      summary = "Import a document file into a project",
      description =
          "As import, with the document sent as a file in the part \"file\": it is read as it"
              + " arrives and its records stream to the database, so its size is not limited by"
              + " memory. The part \"options\" carries preview and the actions.")
  @ProblemResponses({400, 404})
  @PostMapping(
      value = "/api/projects/{projectId}/import/file",
      consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  public ImportResponse importFileIntoProject(
      @PathVariable UUID projectId,
      @RequestPart("file") MultipartFile file,
      @RequestPart(value = "options", required = false) @Nullable ImportOptions options)
      throws IOException {
    ImportOptions chosen = options == null ? ImportOptions.NONE : options;
    try (InputStream in = file.getInputStream()) {
      return portabilityService.importFileInto(
          projectId, in, chosen.preview(), chosen.actions(), currentUser.getCurrentUser());
    }
  }

  @Operation(
      summary = "Import a document file as a new project",
      description = "As import as a new project, with the document sent as a file (see above).")
  @ProblemResponses({400, 403, 409})
  @PostMapping(value = "/api/projects/import/file", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  public ImportResponse importFileProject(
      @RequestPart("file") MultipartFile file,
      @RequestPart(value = "options", required = false) @Nullable ImportOptions options)
      throws IOException {
    ImportOptions chosen = options == null ? ImportOptions.NONE : options;
    try (InputStream in = file.getInputStream()) {
      return portabilityService.importFileProject(
          in, chosen.preview(), chosen.actions(), currentUser.getCurrentUser());
    }
  }

  /** This server as the caller reaches it; the service adds the project's mock path. */
  private static AsyncApi.Server caller(HttpServletRequest http) {
    String forwardedHost = http.getHeader("X-Forwarded-Host");
    String host =
        forwardedHost != null && !forwardedHost.isBlank()
            ? forwardedHost.split(",")[0].strip()
            : http.getHeader("Host");
    if (host == null || host.isBlank()) {
      host = http.getServerName() + ":" + http.getServerPort();
    }
    String proto = http.getHeader("X-Forwarded-Proto");
    boolean secure = proto != null ? proto.strip().startsWith("https") : http.isSecure();
    return new AsyncApi.Server(host, "", secure);
  }
}
