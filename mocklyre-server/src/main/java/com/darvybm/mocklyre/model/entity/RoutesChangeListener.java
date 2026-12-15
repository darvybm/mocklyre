package com.darvybm.mocklyre.model.entity;

import jakarta.persistence.PostPersist;
import jakarta.persistence.PostRemove;
import jakarta.persistence.PostUpdate;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.hibernate.Hibernate;
import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

/**
 * Tells when what the engine keeps in memory of a project (its ProjectRoutes) changes, whoever
 * changes it: it listens to the entities themselves, so a new way to save them needs nothing more.
 * Changes made straight in the database, such as a bulk update, do not pass through here and say so
 * with an event of their own.
 */
@Component
@RequiredArgsConstructor
public class RoutesChangeListener {

  private final ApplicationEventPublisher events;

  @PostPersist
  @PostUpdate
  @PostRemove
  void changed(Object entity) {
    events.publishEvent(new RoutesChangedEvent(projectOf(entity)));
  }

  /** The project something belongs to; null once it was taken out of it. Never reads anything. */
  private static @Nullable UUID projectOf(@Nullable Object entity) {
    if (entity == null || !Hibernate.isInitialized(entity)) {
      return null;
    }
    return switch (Hibernate.unproxy(entity)) {
      case Project project -> project.getId();
      case MockEndpoint endpoint ->
          endpoint.getProject() == null ? null : endpoint.getProject().getId();
      case EndpointResponse response -> projectOf(response.getEndpoint());
      case ResponseRule rule -> projectOf(rule.getResponse());
      case MockResource resource -> resource.getProjectId();
      case MockScenario scenario -> scenario.getProjectId();
      default -> null;
    };
  }
}
