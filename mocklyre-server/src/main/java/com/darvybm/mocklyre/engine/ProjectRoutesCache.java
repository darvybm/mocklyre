package com.darvybm.mocklyre.engine;

import com.darvybm.mocklyre.model.entity.RoutesChangedEvent;
import com.darvybm.mocklyre.stream.StreamsChangedEvent;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Keeps the routes of the projects being called, so a request to a mock finds its answer without
 * the database. A change is seen by the first request after it is saved: the routes are forgotten
 * once the change is committed, before whoever made it gets an answer.
 *
 * <p>It only knows about changes this server makes, like the rest of what runs live (streams,
 * webhooks); anything else, such as editing the database by hand, is seen within {@link #MAX_AGE}.
 */
@Component
public class ProjectRoutesCache {

  static final Duration MAX_AGE = Duration.ofMinutes(1);

  /** The part of the server's memory the routes take at most: one in this many. */
  private static final int MEMORY_SHARE = 16;

  private final ProjectRoutesLoader loader;
  private final Cache<String, ProjectRoutes> routes;

  /** Goes up with every change, so what was read before one is never kept after it. */
  private final AtomicLong changes = new AtomicLong();

  ProjectRoutesCache(ProjectRoutesLoader loader) {
    this.loader = loader;
    this.routes =
        Caffeine.newBuilder()
            .maximumWeight(Runtime.getRuntime().maxMemory() / MEMORY_SHARE)
            .weigher((String publicId, ProjectRoutes project) -> project.weight())
            .expireAfterWrite(MAX_AGE)
            .build();
  }

  /** The routes of the project at a public id; empty when there is none. */
  public Optional<ProjectRoutes> of(String publicId) {
    if (TransactionSynchronizationManager.isActualTransactionActive()) {
      // Inside a transaction its own changes count, and nobody else may see them yet.
      return loader.load(publicId);
    }
    ProjectRoutes kept = routes.getIfPresent(publicId);
    if (kept != null) {
      return Optional.of(kept);
    }
    long before = changes.get();
    Optional<ProjectRoutes> read = loader.load(publicId);
    read.ifPresent(project -> keep(publicId, project, before));
    return read;
  }

  /** Keeps what was read unless something changed meanwhile: it might be from before that. */
  private void keep(String publicId, ProjectRoutes project, long before) {
    if (changes.get() != before) {
      return;
    }
    routes.put(publicId, project);
    if (changes.get() != before) {
      routes.asMap().remove(publicId, project);
    }
  }

  @TransactionalEventListener(fallbackExecution = true)
  void onRoutesChanged(RoutesChangedEvent event) {
    forget(event.projectId());
  }

  /** Covers what is changed in bulk: the active scenario, and projects deleted with their user. */
  @TransactionalEventListener(fallbackExecution = true)
  void onStreamsChanged(StreamsChangedEvent event) {
    forget(event.projectId());
  }

  private void forget(@Nullable UUID projectId) {
    changes.incrementAndGet();
    if (projectId == null) {
      routes.invalidateAll();
    } else {
      // By project, not by public id, which may be what changed.
      routes.asMap().values().removeIf(kept -> projectId.equals(kept.project().getId()));
    }
  }
}
