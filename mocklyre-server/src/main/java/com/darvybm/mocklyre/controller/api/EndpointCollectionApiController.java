package com.darvybm.mocklyre.controller.api;

import com.darvybm.mocklyre.dto.request.CollectionRenameRequest;
import com.darvybm.mocklyre.dto.response.EndpointCollectionResponse;
import com.darvybm.mocklyre.security.CurrentUserProvider;
import com.darvybm.mocklyre.service.EndpointCollectionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(
    name = "Endpoint collections",
    description = "Names that group p-endpoints in the panel; they change no route")
@RestController
@RequestMapping("/api/projects/{projectId}/endpoint-collections")
@RequiredArgsConstructor
public class EndpointCollectionApiController {

  private final EndpointCollectionService collectionService;
  private final CurrentUserProvider currentUser;

  @Operation(summary = "List the collections of a project, with how many endpoints each groups")
  @ProblemResponses({400, 404})
  @GetMapping
  public List<EndpointCollectionResponse> listCollections(@PathVariable UUID projectId) {
    return collectionService.list(projectId, currentUser.getCurrentUser());
  }

  @Operation(
      summary = "Rename a collection",
      description = "Into a name another collection has, both become one.")
  @ProblemResponses({400, 403, 404})
  @PutMapping
  public List<EndpointCollectionResponse> renameCollection(
      @PathVariable UUID projectId, @Valid @RequestBody CollectionRenameRequest request) {
    return collectionService.rename(
        projectId, request.name(), request.newName(), currentUser.getCurrentUser());
  }

  @Operation(summary = "Remove a collection", description = "Its endpoints stay, in no collection.")
  @ProblemResponses({400, 403, 404})
  @DeleteMapping
  public List<EndpointCollectionResponse> removeCollection(
      @PathVariable UUID projectId, @RequestParam String name) {
    return collectionService.ungroup(projectId, name, currentUser.getCurrentUser());
  }
}
