package com.darvybm.mockupapi.dto.response;

import com.darvybm.mockupapi.dto.scenario.ScenarioSequenceStep;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** A sequence, and where it is when it runs. */
public record ScenarioSequenceResponse(
    String name,
    List<ScenarioSequenceStep> steps,
    @Schema(description = "Starts over after the last step instead of stopping.") boolean loop,
    UUID id,
    boolean running,
    @Nullable Instant startedAt,
    @Schema(description = "Where a running sequence is; null when it is stopped.")
        @Nullable Position current,
    Instant createdAt) {

  /** The step a running sequence serves, the seconds it has left and the round it is in. */
  @Schema(name = "ScenarioSequencePosition")
  public record Position(int step, int remainingSeconds, int round) {}
}
