package com.darvybm.mocklyre.engine;

import com.darvybm.mocklyre.model.entity.EndpointResponse;
import com.darvybm.mocklyre.model.entity.MockEndpoint;
import com.darvybm.mocklyre.repository.MockEndpointRepository;
import com.darvybm.mocklyre.repository.MockResourceRepository;
import com.darvybm.mocklyre.repository.MockScenarioRepository;
import com.darvybm.mocklyre.repository.ProjectRepository;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.hibernate.Hibernate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Reads a project's routes whole from the database, in a short transaction of its own. */
@Component
@RequiredArgsConstructor
class ProjectRoutesLoader {

  private final ProjectRepository projects;
  private final MockEndpointRepository endpoints;
  private final MockResourceRepository resources;
  private final MockScenarioRepository scenarios;

  /** The routes of the project at a public id; empty when there is none. */
  @Transactional(readOnly = true)
  Optional<ProjectRoutes> load(String publicId) {
    return projects
        .findByPublicId(publicId)
        .map(project -> {
          Hibernate.initialize(project.getSettings().getAllowedOrigins());
          return new ProjectRoutes(
              project,
              whole(endpoints.findAllByProjectIdAndEnabledTrue(project.getId())),
              resources.findAllByProjectIdOrderByBasePathAsc(project.getId()),
              scenarios.findAllByProjectIdOrderByCreatedAtDesc(project.getId()));
        });
  }

  /** The endpoints with all of their parts, each kind read in batches (see {@code BatchSize}). */
  private static List<MockEndpoint> whole(List<MockEndpoint> endpoints) {
    for (MockEndpoint endpoint : endpoints) {
      for (EndpointResponse response : endpoint.getResponses()) {
        Hibernate.initialize(response.getHeaders());
        // Read through its getter, which hides the collection.
        response.getRules().size();
      }
    }
    return endpoints;
  }
}
