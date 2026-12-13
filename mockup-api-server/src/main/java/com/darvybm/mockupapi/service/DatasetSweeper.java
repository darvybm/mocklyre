package com.darvybm.mockupapi.service;

import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Empties the dataset trash in the background (see {@link ResourceData#trash}).
 *
 * <p>Deleting 100 000 rows in one statement holds a long transaction and competes with the mock for
 * the disk, so it goes {@value #CHUNK} rows at a time, each in a short transaction of its own, and
 * pauses between runs. A trashed dataset is no longer read by anything, so it does not matter how
 * long it takes to go; only that it never slows a request.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DatasetSweeper {

  /** Rows deleted per transaction: small enough to be quick, large enough to make progress. */
  static final int CHUNK = 5_000;

  /** Chunks per run, so one run never keeps the database busy for long. */
  static final int CHUNKS_PER_RUN = 20;

  private final NamedParameterJdbcTemplate jdbc;
  private final TransactionTemplate transactions;

  private record Entry(UUID dataset, UUID resourceId) {}

  @Scheduled(fixedDelayString = "${mockupapi.datasets.sweep-delay-ms:2000}")
  public void sweep() {
    try {
      sweepOnce();
    } catch (RuntimeException e) {
      // The next run tries again; the trash keeps the entry until its rows are gone.
      log.warn("Could not empty the dataset trash", e);
    }
  }

  /**
   * Deletes up to {@link #CHUNKS_PER_RUN} chunks, oldest entries first.
   *
   * @return how many rows it deleted
   */
  public int sweepOnce() {
    int deleted = 0;
    for (int chunk = 0; chunk < CHUNKS_PER_RUN; chunk++) {
      List<Entry> next =
          jdbc.query(
              "SELECT dataset, resource_id FROM dataset_trash ORDER BY queued_at LIMIT 1",
              new MapSqlParameterSource(),
              (row, i) -> new Entry(row.getObject(1, UUID.class), row.getObject(2, UUID.class)));
      if (next.isEmpty()) {
        break;
      }
      Entry entry = next.getFirst();
      Integer rows = transactions.execute(status -> deleteChunk(entry));
      deleted += rows == null ? 0 : rows;
    }
    return deleted;
  }

  /** One chunk of the entry's rows, through the resource's index; the entry goes with the last. */
  private int deleteChunk(Entry entry) {
    MapSqlParameterSource params =
        new MapSqlParameterSource()
            .addValue("dataset", entry.dataset())
            .addValue("resource", entry.resourceId())
            .addValue("chunk", CHUNK);
    int rows =
        jdbc.update(
            "DELETE FROM resource_records WHERE id IN (SELECT id FROM resource_records"
                + " WHERE resource_id = :resource AND dataset = :dataset LIMIT :chunk)",
            params);
    if (rows < CHUNK) {
      jdbc.update(
          "DELETE FROM dataset_trash WHERE resource_id = :resource AND dataset = :dataset", params);
    }
    return rows;
  }
}
