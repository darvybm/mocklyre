package com.darvybm.mocklyre.service;

import java.util.concurrent.atomic.AtomicBoolean;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Tells Postgres to look at the records again after a large list is written. It does so on its own
 * within a minute; until then it plans as if the table were still small and reads a whole list to
 * find one record.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RecordStatistics {

  /** Smaller lists change the plans little, and come often. */
  static final int WORTH_IT = 1_000;

  private final JdbcTemplate jdbc;
  private final AtomicBoolean stale = new AtomicBoolean();

  @TransactionalEventListener(fallbackExecution = true)
  public void onRecordsLoaded(RecordsLoadedEvent event) {
    if (event.count() >= WORTH_IT) {
      stale.set(true);
    }
  }

  /** Once for all the lists written since the last time. It reads a sample, not the whole table. */
  @Scheduled(fixedDelay = 500)
  public void refresh() {
    if (!stale.getAndSet(false)) {
      return;
    }
    try {
      jdbc.execute("ANALYZE resource_records");
    } catch (RuntimeException e) {
      log.warn("The statistics of the records could not be refreshed", e);
    }
  }
}
