package com.darvybm.mockupapi.dto.scenario;

import com.darvybm.mockupapi.model.enums.ScenarioDataSource;
import com.darvybm.mockupapi.model.enums.ScenarioTemplate;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** The records a scenario serves, kept apart from the real ones, and how many it holds. */
public record ScenarioData(
    ScenarioDataSource source,
    @Nullable ScenarioTemplate template,
    @Nullable UUID snapshotId,
    @Nullable String snapshotName,
    int resourceCount,
    int recordCount) {

  /** Whether these records were made from the same choice as a request asks. */
  public boolean madeFrom(ScenarioDataRequest request) {
    return source == request.source()
        && (source != ScenarioDataSource.TEMPLATE || template == request.template())
        && (source != ScenarioDataSource.SNAPSHOT
            || (snapshotId != null && snapshotId.equals(request.snapshotId())));
  }
}
