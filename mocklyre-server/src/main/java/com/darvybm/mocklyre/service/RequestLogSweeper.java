package com.darvybm.mocklyre.service;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Drops the requests past the inspector's limits, every few seconds and from a single thread. Done
 * with each request, several deletes went for the same rows at once and locked each other.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RequestLogSweeper {

  private final RequestLogService service;

  /** The projects that recorded requests since the last time. */
  private final Set<UUID> grown = ConcurrentHashMap.newKeySet();

  void recorded(UUID projectId) {
    grown.add(projectId);
  }

  @Scheduled(fixedDelayString = "${mocklyre.inspector.sweep-delay-ms:5000}")
  public void sweep() {
    for (UUID projectId : grown) {
      grown.remove(projectId);
      try {
        service.prune(projectId);
      } catch (RuntimeException e) {
        log.warn("Could not drop the old requests of project {}", projectId, e);
      }
    }
  }
}
