package com.darvybm.mocklyre.service;

import com.darvybm.mocklyre.engine.MockRequestHandledEvent;
import jakarta.annotation.PreDestroy;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Records every request the engine answers for a project. Recording runs apart, so the mock answers
 * without waiting for the database; the {@code test} profile records in place to keep tests
 * deterministic.
 *
 * <p>Mocks answer faster than their requests are saved. Only a few are saved at once, so the mocks
 * that read or change records always find a connection to the database; and only so many wait for
 * their turn, so a long burst does not fill the memory: from there on a mock answers once there is
 * room for its request.
 */
@Slf4j
@Component
public class RequestLogRecorder {

  /** Requests saved at once: less than half of the connections there are (10). */
  static final int SAVED_AT_ONCE = 4;

  /** Requests that wait to be saved, each with its bodies. */
  static final int MAX_WAITING = 500;

  private final RequestLogService service;
  private final RequestLogSweeper sweeper;
  private final RequestHours hours;
  private final boolean async;

  private final Semaphore room = new Semaphore(MAX_WAITING, true);
  private final ExecutorService savers =
      Executors.newFixedThreadPool(
          SAVED_AT_ONCE, Thread.ofVirtual().name("inspector-recorder-", 0).factory());

  RequestLogRecorder(
      RequestLogService service,
      RequestLogSweeper sweeper,
      RequestHours hours,
      @Value("${mocklyre.inspector.async:true}") boolean async) {
    this.service = service;
    this.sweeper = sweeper;
    this.hours = hours;
    this.async = async;
  }

  @EventListener
  public void onRequestHandled(MockRequestHandledEvent event) {
    if (event.projectId() == null) {
      return;
    }
    hours.count(event);
    if (!async) {
      record(event);
      return;
    }
    room.acquireUninterruptibly();
    savers.execute(() -> {
      try {
        record(event);
      } finally {
        room.release();
      }
    });
  }

  private void record(MockRequestHandledEvent event) {
    try {
      service.record(event);
      sweeper.recorded(Objects.requireNonNull(event.projectId()));
    } catch (RuntimeException e) {
      log.warn("Could not record a request of project {}", event.projectId(), e);
    }
  }

  /** Saves the ones that wait before the server stops. */
  @PreDestroy
  void finish() throws InterruptedException {
    savers.shutdown();
    if (!savers.awaitTermination(5, TimeUnit.SECONDS)) {
      log.warn("Some of the last requests were not recorded");
    }
  }
}
