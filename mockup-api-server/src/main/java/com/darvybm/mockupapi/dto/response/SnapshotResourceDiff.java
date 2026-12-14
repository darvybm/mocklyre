package com.darvybm.mockupapi.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

public record SnapshotResourceDiff(
    @Schema(description = "Null when the resource no longer exists.") @Nullable UUID resourceId,
    String name,
    String basePath,
    Status status,
    int added,
    int removed,
    int changed,
    int snapshotCount,
    int currentCount) {

  public enum Status {
    SAME,
    CHANGED,
    ONLY_IN_SNAPSHOT,
    ONLY_NOW
  }
}
