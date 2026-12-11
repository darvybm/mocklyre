package com.darvybm.mockupapi.service;

import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Switches the active scenario of projects with a running sequence when a step ends. Sequences that
 * were running before a restart go on from where they are, as their position comes from when they
 * started.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ScenarioSequenceRunner {

  private final ScenarioSequenceService sequences;

  @Scheduled(fixedDelay = 1_000, initialDelay = 1_000)
  public void tick() {
    for (UUID projectId : sequences.runningProjects()) {
      try {
        sequences.sync(projectId);
      } catch (RuntimeException e) {
        // A change made at the same time wins; the next tick catches up.
        log.debug("Could not move the sequence of project {} on", projectId, e);
      }
    }
  }
}
