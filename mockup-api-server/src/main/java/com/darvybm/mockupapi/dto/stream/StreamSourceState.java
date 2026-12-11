package com.darvybm.mockupapi.dto.stream;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * A state a source can be in, such as "charging" or "offline". Each source is in one at a time,
 * stays in it a while and then moves to another.
 */
public record StreamSourceState(
    String name,
    @Schema(description = "Share of the sources that start in it, 0 to 100; all add up to 100.")
        int startPercent,
    @Schema(description = "It stays between these many minutes before moving on.") int minMinutes,
    int maxMinutes,
    @Schema(description = "Where it can go next, each with a weight; empty stays in it for good.")
        List<StreamStateNext> next,
    @Schema(description = "Sends nothing while in it, not even notices.") boolean silent,
    @Schema(description = "Live values held at a number while in it.") List<StreamStateHold> hold) {

  public StreamSourceState {
    next = next == null ? List.of() : List.copyOf(next);
    hold = hold == null ? List.of() : List.copyOf(hold);
  }
}
