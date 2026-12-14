package com.darvybm.mockupapi.controller.api;

import com.darvybm.mockupapi.dto.request.ExportRequest;
import com.darvybm.mockupapi.dto.request.ImportRequest;
import com.darvybm.mockupapi.dto.response.ExportResponse;
import com.darvybm.mockupapi.dto.response.ImportResponse;
import com.darvybm.mockupapi.portability.AsyncApi;
import com.darvybm.mockupapi.portability.PortabilityService;
import com.darvybm.mockupapi.security.CurrentUserProvider;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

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
