package com.darvybm.mockupapi.scenario;

import java.time.Clock;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Counts the requests answered with each scenario in the last minute, for its rate limit. */
@Component
@RequiredArgsConstructor
public class ScenarioRateLimiter {

  static final long WINDOW_MS = 60_000;

  private final Map<UUID, Deque<Long>> recent = new ConcurrentHashMap<>();
  private final Clock clock;

  /** Counts one more request and says how many there were in the last minute, this one included. */
  public int count(UUID scenarioId) {
    long now = clock.millis();
    Deque<Long> times = recent.computeIfAbsent(scenarioId, id -> new ArrayDeque<>());
    synchronized (times) {
      while (!times.isEmpty() && now - times.peekFirst() >= WINDOW_MS) {
        times.pollFirst();
      }
      times.addLast(now);
      return times.size();
    }
  }
}
