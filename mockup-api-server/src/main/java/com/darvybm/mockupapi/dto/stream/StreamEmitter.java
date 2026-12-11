package com.darvybm.mockupapi.dto.stream;

import com.darvybm.mockupapi.dto.request.ResourceFieldDto;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/**
 * What sends a stream's events, such as a thermometer: what each one is, which never changes, and
 * what it keeps and changes over time. The stream simulates entityCount of them.
 */
public record StreamEmitter(
    @Schema(
            description =
                "Whether the stream uses sources. Without them each event is made on its own, and"
                    + " the stream sends as a single source.")
        boolean enabled,
    @Schema(description = "What one of them is called, such as \"Termómetro\".") String name,
    @Nullable String icon,
    @Schema(description = "Their ids are this and a number: \"therm-\" gives therm-01, therm-02…")
        String idPrefix,
    @Schema(description = "Made once for each source and kept, such as its model or location.")
        List<ResourceFieldDto> traits,
    List<StreamStateValue> state,
    @Schema(description = "States its sources move between; empty for none.")
        List<StreamSourceState> states,
    @Schema(description = "Which draw the sources take: another seed gives other values.") int seed,
    @Schema(
            description =
                "Values set by hand for some sources, by their number from 1: a trait's value, or"
                    + " where a live value starts. They win over the draw.")
        Map<String, Map<String, Object>> pinned) {

  /** A source as a new stream gets it: off, with nothing of its own yet. */
  public static final StreamEmitter NONE =
      new StreamEmitter(
          false, "Fuente", null, "item-", List.of(), List.of(), List.of(), 0, Map.of());

  public StreamEmitter {
    traits = traits == null ? List.of() : List.copyOf(traits);
    state = state == null ? List.of() : List.copyOf(state);
    states = states == null ? List.of() : List.copyOf(states);
    pinned = pinned == null ? Map.of() : pinned;
  }

  /** The id of the source at a position, from 0: "therm-" and 6 give "therm-07". */
  public String sourceId(int index) {
    String number = String.valueOf(index + 1);
    return idPrefix + (number.length() < 2 ? "0" + number : number);
  }

  /** What was set by hand for the source at a position, from 0. */
  public Map<String, Object> pinnedOf(int index) {
    Map<String, Object> own = pinned.get(String.valueOf(index + 1));
    return own == null ? Map.of() : own;
  }
}
