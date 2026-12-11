package com.darvybm.mockupapi.dto.stream;

import com.darvybm.mockupapi.model.enums.StreamChaosKind;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/** Ways the stream misbehaves on purpose; every kind's settings are kept, only active apply. */
public record StreamChaos(
    List<StreamChaosKind> active,
    @Schema(description = "Percentages of events, 0 to 100.") int duplicatePercent,
    int outOfOrderPercent,
    @Schema(description = "How late an event out of order may arrive.") int maxDelaySeconds,
    int missingPercent,
    int wrongTypePercent,
    int brokenJsonPercent,
    @Schema(description = "The connection drops this often, for this long.")
        int disconnectEveryMinutes,
    int disconnectSeconds,
    @Schema(description = "SSE: the event arrives in two writes; WebSocket: in two frames.")
        int splitPercent,
    @Schema(description = "A field appears or changes type this often.") int driftEveryMinutes,
    @Schema(description = "Every client is dropped at once this often.") int massEveryMinutes,
    @Schema(description = "Sending stops this often, for this long; what piled up goes at once.")
        int stallEveryMinutes,
    int stallSeconds,
    @Schema(description = "A connection is closed as unauthorized after this long.")
        int tokenMinutes,
    @Schema(description = "This share of new connections is refused with rejectStatus.")
        int rejectPercent,
    @Schema(allowableValues = {"401", "429", "503"}) int rejectStatus,
    @Schema(description = "New connections wait this long before the first byte.")
        int handshakeSeconds) {

  /** No chaos, with settings ready for when a kind is turned on. */
  public static final StreamChaos NONE =
      new StreamChaos(List.of(), 2, 5, 10, 1, 1, 1, 30, 15, 5, 60, 120, 10, 20, 15, 10, 503, 3);

  public StreamChaos {
    active = active == null ? List.of() : List.copyOf(active);
  }

  public boolean on(StreamChaosKind kind) {
    return active.contains(kind);
  }
}
