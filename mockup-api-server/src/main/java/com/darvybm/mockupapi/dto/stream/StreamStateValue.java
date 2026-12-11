package com.darvybm.mockupapi.dto.stream;

import com.darvybm.mockupapi.model.enums.StreamStateChange;
import io.swagger.v3.oas.annotations.media.Schema;
import org.jspecify.annotations.Nullable;

/** A number each source keeps and changes over time, such as a temperature or a battery. */
public record StreamStateValue(
    String name,
    @Schema(
            description =
                "Each source starts at a value between these two; null for both starts it anywhere"
                    + " in its range.")
        @Nullable Double startMin,
    @Nullable Double startMax,
    StreamStateChange change,
    @Schema(
            description =
                "WAVE: how far it swings either way; DRIFT: the most it moves a minute; DOWN, UP"
                    + " and CYCLE: how much it moves an hour. Ignored when STEADY.")
        double amount,
    @Schema(description = "WAVE: minutes from one peak to the next.") int periodMinutes,
    @Schema(description = "Its range: it never goes below or above these.") double floor,
    double ceiling,
    int decimals,
    @Nullable String unit) {

  /** Whether it starts between values of its own, rather than anywhere in its range. */
  public boolean startsOwn() {
    return startMin != null && startMax != null;
  }
}
