package com.darvybm.mockupapi.dto.stream;

import com.darvybm.mockupapi.model.enums.StreamRateScope;
import com.darvybm.mockupapi.model.enums.StreamRhythmMode;
import io.swagger.v3.oas.annotations.media.Schema;
import org.jspecify.annotations.Nullable;

/** How the rate moves; every mode's settings are kept, so switching modes loses nothing. */
public record StreamRhythm(
    StreamRhythmMode mode,
    @Schema(description = "Every rate below, and the stream's base rate, read this way.")
        StreamRateScope scope,
    @Schema(description = "RANDOM: the slowest and fastest rates.") int minPerMinute,
    int maxPerMinute,
    @Schema(description = "BURSTS: how often one starts, how long it lasts and its rate.")
        int burstEverySeconds,
    int burstSeconds,
    int burstPerMinute,
    @Schema(
            description =
                "DAILY: the busiest hour, 0 to 23, and how many times the rate it reaches.")
        int peakHour,
    double peakFactor,
    @Schema(description = "When the stream pauses on its own; null to send until paused by hand.")
        @Nullable StreamStop stop) {

  public static final int MAX_PER_MINUTE = 60_000;

  /** A rhythm around a rate, steady until another mode is picked. */
  public static StreamRhythm around(int eventsPerMinute) {
    return new StreamRhythm(
        StreamRhythmMode.CONSTANT,
        StreamRateScope.TOTAL,
        Math.max(1, Math.round(eventsPerMinute / 2f)),
        Math.min(MAX_PER_MINUTE, eventsPerMinute * 2),
        60,
        10,
        Math.min(MAX_PER_MINUTE, eventsPerMinute * 5),
        13,
        3,
        null);
  }

  /** How many times each rate counts: once, or once per source. */
  public int factor(int entityCount) {
    return scope == StreamRateScope.PER_ENTITY ? Math.max(entityCount, 1) : 1;
  }
}
