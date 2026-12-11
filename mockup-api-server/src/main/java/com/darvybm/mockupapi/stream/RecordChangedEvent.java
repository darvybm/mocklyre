package com.darvybm.mockupapi.stream;

import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * Records of a resource changed, in one dataset: the real records or those a scenario keeps apart.
 * One record created, changed or deleted brings it and what happened ("created", "updated" or
 * "deleted"), which streams of the changes and webhooks send; many at once (regenerated, restored,
 * replaced) bring neither.
 */
public record RecordChangedEvent(
    UUID projectId,
    UUID resourceId,
    UUID dataset,
    @Nullable String op,
    @Nullable Map<String, Object> record) {

  public static RecordChangedEvent many(UUID projectId, UUID resourceId, UUID dataset) {
    return new RecordChangedEvent(projectId, resourceId, dataset, null, null);
  }
}
