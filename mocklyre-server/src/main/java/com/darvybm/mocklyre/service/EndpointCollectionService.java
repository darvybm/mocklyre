package com.darvybm.mocklyre.service;

import com.darvybm.mocklyre.dto.response.EndpointCollectionResponse;
import com.darvybm.mocklyre.exception.InvalidFieldsException;
import com.darvybm.mocklyre.mapper.MockEndpointMapper;
import com.darvybm.mocklyre.model.entity.MockEndpoint;
import com.darvybm.mocklyre.model.entity.Project;
import com.darvybm.mocklyre.model.entity.User;
import com.darvybm.mocklyre.repository.MockEndpointRepository;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Collections of p-endpoints. A collection is only a name the endpoints share: it exists while one
 * of them has it, and renaming or removing it changes those endpoints, never their routes.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class EndpointCollectionService {

  private final MockEndpointRepository endpointRepository;
  private final ProjectService projectService;

  public List<EndpointCollectionResponse> list(UUID projectId, User owner) {
    Project project = projectService.getOwnedProject(projectId, owner);
    return endpointRepository.findCollections(project.getId());
  }

  /** Gives the endpoints of a collection another name; into an existing one, they join it. */
  @Transactional
  public List<EndpointCollectionResponse> rename(
      UUID projectId, String name, String newName, User owner) {
    Project project = projectService.getOwnedProject(projectId, owner);
    String target = MockEndpointMapper.collectionName(newName);
    if (target == null) {
      throw InvalidFieldsException.of("newName", "must not be blank");
    }
    endpointsOf(project, name).forEach(endpoint -> endpoint.setCollection(target));
    endpointRepository.flush();
    return endpointRepository.findCollections(project.getId());
  }

  /** Takes every endpoint out of the collection; the endpoints stay. */
  @Transactional
  public List<EndpointCollectionResponse> ungroup(UUID projectId, String name, User owner) {
    Project project = projectService.getOwnedProject(projectId, owner);
    endpointsOf(project, name).forEach(endpoint -> endpoint.setCollection(null));
    endpointRepository.flush();
    return endpointRepository.findCollections(project.getId());
  }

  private List<MockEndpoint> endpointsOf(Project project, String name) {
    String clean = MockEndpointMapper.collectionName(name);
    return clean == null
        ? List.of()
        : endpointRepository.findAllByProjectIdAndCollection(project.getId(), clean);
  }
}
