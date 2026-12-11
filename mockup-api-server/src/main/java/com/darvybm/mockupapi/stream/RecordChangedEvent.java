package com.darvybm.mockupapi.stream;

import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * Records of a resource changed. One record created, changed or deleted brings it and what happened
 * ("created", "updated" or "deleted"), which streams of the changes send; many at once
 * (regenerated, restored, replaced) bring neither.
 */
public record RecordChangedEvent(
    UUID projectId, UUID resourceId, @Nullable String op, @Nullable Map<String, Object> record) {

  public static RecordChangedEvent many(UUID projectId, UUID resourceId) {
    return new RecordChangedEvent(projectId, resourceId, null, null);
  }
}
