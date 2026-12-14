package com.darvybm.mockupapi.controller.api;

import com.darvybm.mockupapi.dto.request.ResourceRequest;
import com.darvybm.mockupapi.dto.response.ResourceDetailResponse;
import com.darvybm.mockupapi.dto.response.ResourceSummaryResponse;
import com.darvybm.mockupapi.security.CurrentUserProvider;
import com.darvybm.mockupapi.service.ResourceService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Resources", description = "Collections of records served with CRUD routes")
@RestController
@RequestMapping("/api/projects/{projectId}/resources")
@RequiredArgsConstructor
public class ResourceApiController {

  private final ResourceService resourceService;
  private final CurrentUserProvider currentUser;

  @Operation(summary = "List the resources", description = "By base path.")
  @ProblemResponses({400, 404})
  @GetMapping
  public List<ResourceSummaryResponse> listResources(@PathVariable UUID projectId) {
    return resourceService.list(projectId, currentUser.getCurrentUser());
  }

  @Operation(
      summary = "Create a resource",
      description =
          "Without records, 20 are generated from the fields in the project's data language.")
  @ProblemResponses({400, 403, 404, 409, 422})
  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  public ResourceDetailResponse createResource(
      @PathVariable UUID projectId, @Valid @RequestBody ResourceRequest request) {
    return resourceService.create(projectId, request, currentUser.getCurrentUser());
  }

  @Operation(summary = "Get a resource")
  @ProblemResponses({400, 404})
  @GetMapping("/{id}")
  public ResourceDetailResponse getResource(@PathVariable UUID projectId, @PathVariable UUID id) {
    return resourceService.get(projectId, id, currentUser.getCurrentUser());
  }

  @Operation(
      summary = "Change a resource",
      description =
          "Records keep the values of unchanged fields; new or changed fields get new values.")
  @ProblemResponses({400, 403, 404, 409, 422})
  @PutMapping("/{id}")
  public ResourceDetailResponse updateResource(
      @PathVariable UUID projectId,
      @PathVariable UUID id,
      @Valid @RequestBody ResourceRequest request) {
    return resourceService.update(projectId, id, request, currentUser.getCurrentUser());
  }

  @Operation(summary = "Delete a resource", description = "Its records go with it.")
  @ProblemResponses({400, 403, 404})
  @DeleteMapping("/{id}")
  public ResponseEntity<Void> deleteResource(@PathVariable UUID projectId, @PathVariable UUID id) {
    resourceService.delete(projectId, id, currentUser.getCurrentUser());
    return ResponseEntity.noContent().build();
  }
}
