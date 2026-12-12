package com.darvybm.mockupapi.controller.api;

import com.darvybm.mockupapi.dto.request.DocsSharingRequest;
import com.darvybm.mockupapi.dto.response.DocsResponse;
import com.darvybm.mockupapi.dto.response.DocsSharingResponse;
import com.darvybm.mockupapi.security.CurrentUserProvider;
import com.darvybm.mockupapi.service.DocsService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Docs", description = "A project's docs, private or shared through its public id")
@RestController
@RequiredArgsConstructor
public class DocsApiController {

  private final DocsService docsService;
  private final CurrentUserProvider currentUser;

  @Operation(
      summary = "Get a project's docs",
      description =
          "Its resources, enabled endpoints, streams and webhooks, with examples and without"
              + " secrets.")
  @ProblemResponses({400, 404})
  @GetMapping("/api/projects/{projectId}/docs")
  public DocsResponse getDocs(@PathVariable UUID projectId) {
    return docsService.docs(projectId, currentUser.getCurrentUser());
  }

  @Operation(
      summary = "Share a project's docs or stop sharing them",
      description =
          "Shared, anyone with the project's public id can read them, without signing in.")
  @ProblemResponses({400, 404})
  @PutMapping("/api/projects/{projectId}/docs/sharing")
  public DocsSharingResponse setDocsSharing(
      @PathVariable UUID projectId, @RequestBody DocsSharingRequest request) {
    return new DocsSharingResponse(
        docsService.setShared(projectId, request.shared(), currentUser.getCurrentUser()));
  }

  @Operation(
      summary = "Read shared docs",
      description = "Without signing in; not found unless the owner shared them.")
  @SecurityRequirements
  @ProblemResponses(404)
  @GetMapping("/api/public/docs/{publicId}")
  public DocsResponse getPublicDocs(@PathVariable String publicId) {
    return docsService.publicDocs(publicId);
  }
}
