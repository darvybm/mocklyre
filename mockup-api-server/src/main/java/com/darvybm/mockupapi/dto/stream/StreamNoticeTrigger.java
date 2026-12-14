package com.darvybm.mockupapi.dto.stream;

import com.darvybm.mockupapi.model.enums.StreamNoticeKind;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * When a notice is sent: once on entering or leaving a state, once each time a live value meets a
 * condition, or every so many seconds.
 */
public record StreamNoticeTrigger(
    StreamNoticeKind kind,
    @Schema(description = "ENTER and EXIT: the states it follows.") List<String> states,
    @Schema(description = "WHEN: sent once each time it becomes true.")
        @Nullable StreamCondition condition,
    @Schema(description = "EVERY: seconds between two, for each source.") int everySeconds) {

  public StreamNoticeTrigger {
    states = states == null ? List.of() : List.copyOf(states);
  }
}
