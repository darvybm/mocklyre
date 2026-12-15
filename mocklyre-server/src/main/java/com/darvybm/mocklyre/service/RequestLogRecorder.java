package com.darvybm.mocklyre.service;

import com.darvybm.mocklyre.engine.MockRequestHandledEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Records every request the engine answers for a project: in the traffic of the last day, in the
 * usage of its endpoint and in the inspector. All three keep it in memory and save it apart, so the
 * mock answers without waiting for the database; the {@code test} profile saves in place to keep
 * tests deterministic.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RequestLogRecorder {

  private final RequestLogService inspector;
  private final RequestHours hours;
  private final EndpointUsageStore usage;

  /** Never fails: the mock has its answer, and whoever called it is waiting for it. */
  @EventListener
  public void onRequestHandled(MockRequestHandledEvent event) {
    if (event.projectId() == null) {
      return;
    }
    try {
      hours.count(event);
      usage.count(event);
      inspector.record(event);
    } catch (RuntimeException e) {
      log.warn("Could not record a request of project {}", event.projectId(), e);
    }
  }
}
