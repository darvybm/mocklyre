package com.darvybm.mocklyre.service;

import com.darvybm.mocklyre.dto.response.RequestLogSummaryResponse;
import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.time.Duration;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.http.MediaType;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * Pushes each recorded request to the inspectors open on its project, as Server-Sent Events. A
 * comment every 20 seconds keeps idle connections open through proxies; browsers reconnect on their
 * own when a connection times out.
 *
 * <p>Each inspector has a queue and a thread that writes to it. Writing waits for the browser to
 * read, and one that does not (a tab put to sleep) would otherwise hold up whoever recorded the
 * request, with its database connection, until no mock could answer.
 */
@Component
public class InspectorStream {

  static final String EVENT = "request";

  /** Events waiting for one inspector at most; the oldest go first. The list has them all. */
  static final int QUEUE = 256;

  private static final long TIMEOUT_MS = Duration.ofMinutes(30).toMillis();

  private final Map<UUID, Set<Viewer>> viewers = new ConcurrentHashMap<>();

  /** An open inspector and what waits to be sent to it. */
  private final class Viewer {
    final UUID projectId;
    final SseEmitter emitter = new SseEmitter(TIMEOUT_MS);
    final BlockingQueue<SseEmitter.SseEventBuilder> queue = new ArrayBlockingQueue<>(QUEUE);
    final Thread writer = Thread.ofVirtual().name("inspector-viewer").unstarted(this::write);

    Viewer(UUID projectId) {
      this.projectId = projectId;
    }

    /** Adds an event without ever waiting. */
    void offer(SseEmitter.SseEventBuilder event) {
      while (!queue.offer(event)) {
        queue.poll();
      }
    }

    private void write() {
      try {
        while (!Thread.currentThread().isInterrupted()) {
          emitter.send(queue.take());
        }
      } catch (IOException | IllegalStateException e) {
        // The browser went away; the emitter is done.
        remove(this);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
      }
    }
  }

  public SseEmitter subscribe(UUID projectId) {
    Viewer viewer = new Viewer(projectId);
    viewers.compute(
        projectId,
        (id, open) -> {
          Set<Viewer> all = open == null ? ConcurrentHashMap.newKeySet() : open;
          all.add(viewer);
          return all;
        });
    viewer.emitter.onCompletion(() -> remove(viewer));
    viewer.emitter.onTimeout(() -> remove(viewer));
    viewer.emitter.onError(error -> remove(viewer));
    viewer.offer(SseEmitter.event().comment("connected"));
    viewer.writer.start();
    return viewer.emitter;
  }

  public void publish(UUID projectId, RequestLogSummaryResponse request) {
    for (Viewer viewer : viewers.getOrDefault(projectId, Set.of())) {
      viewer.offer(SseEmitter.event().name(EVENT).data(request, MediaType.APPLICATION_JSON));
    }
  }

  @Scheduled(fixedRate = 20_000)
  void heartbeat() {
    viewers
        .values()
        .forEach(open -> open.forEach(viewer -> viewer.offer(SseEmitter.event().comment("ping"))));
  }

  /** Number of inspectors open on the project. */
  int subscribers(UUID projectId) {
    return viewers.getOrDefault(projectId, Set.of()).size();
  }

  @PreDestroy
  void stop() {
    viewers.values().forEach(open -> open.forEach(viewer -> viewer.writer.interrupt()));
  }

  private void remove(Viewer viewer) {
    viewers.computeIfPresent(
        viewer.projectId,
        (id, open) -> {
          open.remove(viewer);
          return open.isEmpty() ? null : open;
        });
    viewer.writer.interrupt();
  }
}
