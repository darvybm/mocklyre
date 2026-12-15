package com.darvybm.mocklyre.service;

import com.darvybm.mocklyre.model.entity.RequestLog;
import com.darvybm.mocklyre.repository.ProjectRepository;
import com.darvybm.mocklyre.repository.RequestLogRepository;
import jakarta.annotation.PreDestroy;
import jakarta.persistence.EntityManager;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.ReentrantLock;
import lombok.extern.slf4j.Slf4j;
import org.hibernate.Session;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Saves the inspector's requests. They wait in memory and are saved together every second, so a
 * mock answers without the database however many requests it gets; of a burst, only those the
 * inspector would keep are saved. The {@code test} profile saves them one by one, to keep tests
 * deterministic.
 *
 * <p>Whoever reads them saves the ones that wait first (see {@link #flush(UUID)}), so a request is
 * found as soon as it is answered. If the server is killed, its last second of requests is lost.
 */
@Slf4j
@Component
public class RequestLogStore {

  /** Requests kept per project; older ones are dropped a few seconds after new ones arrive. */
  static final int KEEP = 500;

  /** Requests older than this are dropped too. */
  static final Duration RETENTION = Duration.ofDays(7);

  /** The part of the server's memory the requests that wait take at most: one in this many. */
  private static final int MEMORY_SHARE = 16;

  private final RequestLogRepository logs;
  private final ProjectRepository projects;
  private final EntityManager entities;
  private final TransactionTemplate transactions;
  private final Clock clock;
  private final boolean async;
  private final long maxBytes;

  /** The requests that wait, by project. Each one's are only touched through the map's own lock. */
  private final Map<UUID, Waiting> waiting = new ConcurrentHashMap<>();

  /** What the requests that wait or are being saved take. */
  private final AtomicLong bytes = new AtomicLong();

  /**
   * One project is saved at a time: it takes a single connection from the mocks, and whoever reads
   * after waiting for it sees what was being saved. Never waited for inside a transaction, whose
   * connection the one who holds it may need.
   */
  private final ReentrantLock saving = new ReentrantLock(true);

  /** The projects with new requests since the last time old ones were dropped. */
  private final Set<UUID> grown = ConcurrentHashMap.newKeySet();

  @Autowired
  RequestLogStore(
      RequestLogRepository logs,
      ProjectRepository projects,
      EntityManager entities,
      TransactionTemplate transactions,
      Clock clock,
      @Value("${mocklyre.inspector.async:true}") boolean async) {
    this(
        logs,
        projects,
        entities,
        transactions,
        clock,
        async,
        Runtime.getRuntime().maxMemory() / MEMORY_SHARE);
  }

  RequestLogStore(
      RequestLogRepository logs,
      ProjectRepository projects,
      EntityManager entities,
      TransactionTemplate transactions,
      Clock clock,
      boolean async,
      long maxBytes) {
    this.logs = logs;
    this.projects = projects;
    this.entities = entities;
    this.transactions = transactions;
    this.clock = clock;
    this.async = async;
    this.maxBytes = maxBytes;
  }

  /** A project's requests that wait, oldest first, never more than the inspector keeps. */
  private final class Waiting {
    final Deque<RequestLog> requests = new ArrayDeque<>();
    volatile long size;

    void add(RequestLog request) {
      requests.addLast(request);
      grow(request.weight());
      if (requests.size() > KEEP) {
        dropOldest();
      }
    }

    void dropOldest() {
      grow(-requests.removeFirst().weight());
    }

    private void grow(long by) {
      size += by;
      bytes.addAndGet(by);
    }
  }

  /** Adds a request a project answered. */
  public void add(RequestLog request) {
    waiting.compute(
        request.getProjectId(),
        (id, open) -> {
          Waiting all = open == null ? new Waiting() : open;
          all.add(request);
          return all;
        });
    makeRoom();
    if (!async) {
      flush(request.getProjectId());
    }
  }

  /** Past the memory they may take, drops the oldest ones of whoever takes the most. */
  private void makeRoom() {
    while (bytes.get() > maxBytes) {
      UUID largest =
          waiting.entrySet().stream()
              .max(Comparator.comparingLong(entry -> entry.getValue().size))
              .map(Map.Entry::getKey)
              .orElse(null);
      if (largest == null) {
        return;
      }
      waiting.computeIfPresent(
          largest,
          (id, open) -> {
            open.dropOldest();
            return open.requests.isEmpty() ? null : open;
          });
    }
  }

  /** Saves every request that waits. */
  @Scheduled(fixedDelayString = "${mocklyre.inspector.save-delay-ms:1000}")
  @PreDestroy
  public void flush() {
    waiting.keySet().forEach(this::flush);
  }

  /** Saves the project's requests that wait; once done, all it answered before are saved. */
  public void flush(UUID projectId) {
    saving.lock();
    try {
      Waiting taken = waiting.remove(projectId);
      if (taken == null) {
        return;
      }
      List<RequestLog> left = save(projectId, List.copyOf(taken.requests));
      bytes.addAndGet(-taken.size);
      if (!left.isEmpty()) {
        putBack(projectId, left);
      }
    } finally {
      saving.unlock();
    }
  }

  /** Saves them together; returns the ones to try again later. */
  private List<RequestLog> save(UUID projectId, List<RequestLog> requests) {
    try {
      transactions.executeWithoutResult(status -> insert(projectId, requests));
      grown.add(projectId);
      return List.of();
    } catch (DataIntegrityViolationException e) {
      if (requests.size() > 1) {
        return saveApart(projectId, requests);
      }
      log.warn("Could not record a request of project {}", projectId, e);
      return List.of();
    } catch (RuntimeException e) {
      log.warn("Could not record the requests of project {} yet", projectId, e);
      return requests;
    }
  }

  /** So that one the database refuses does not take the others with it. */
  private List<RequestLog> saveApart(UUID projectId, List<RequestLog> requests) {
    for (int i = 0; i < requests.size(); i++) {
      if (!save(projectId, List.of(requests.get(i))).isEmpty()) {
        return requests.subList(i, requests.size());
      }
    }
    return List.of();
  }

  private void insert(UUID projectId, List<RequestLog> requests) {
    // Held until these are saved, so a project deleted meanwhile is found gone now, not when
    // saving.
    if (projects.holdId(projectId).isEmpty()) {
      return;
    }
    entities.unwrap(Session.class).setJdbcBatchSize(requests.size());
    requests.forEach(entities::persist);
  }

  /** Before the ones that came meanwhile, to be saved with them. */
  private void putBack(UUID projectId, List<RequestLog> requests) {
    waiting.compute(
        projectId,
        (id, newer) -> {
          Waiting all = new Waiting();
          requests.forEach(all::add);
          if (newer != null) {
            newer.requests.forEach(all::add);
            bytes.addAndGet(-newer.size);
          }
          return all;
        });
    makeRoom();
  }

  /** Deletes all of the project's requests, saved or not. */
  public void clear(UUID projectId) {
    saving.lock();
    try {
      Waiting dropped = waiting.remove(projectId);
      if (dropped != null) {
        bytes.addAndGet(-dropped.size);
      }
      transactions.executeWithoutResult(status -> logs.deleteAllByProject(projectId));
    } finally {
      saving.unlock();
    }
  }

  /**
   * Drops the requests past the inspector's limits, every few seconds and from a single thread.
   * Done with each request, several deletes went for the same rows at once and locked each other.
   */
  @Scheduled(fixedDelayString = "${mocklyre.inspector.sweep-delay-ms:5000}")
  public void sweep() {
    for (UUID projectId : grown) {
      grown.remove(projectId);
      try {
        transactions.executeWithoutResult(
            status -> logs.prune(projectId, clock.instant().minus(RETENTION), KEEP));
      } catch (RuntimeException e) {
        log.warn("Could not drop the old requests of project {}", projectId, e);
      }
    }
  }
}
