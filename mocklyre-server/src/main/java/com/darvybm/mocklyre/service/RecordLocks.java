package com.darvybm.mocklyre.service;

import java.util.Collection;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Who may change a resource's records at once. Changing one reads before it writes, and two that
 * read the same undo or repeat each other, so each change waits only for those it can clash with:
 *
 * <ul>
 *   <li>Changes to single records go on together ({@link #one}). Two of the same record wait for
 *       each other at its row (see {@code MockRecordRepository#findLockedByResourceId...}), and two
 *       that save the same value in a unique field, at the value ({@link #values}).
 *   <li>What goes through the list and needs it still (giving the records new fields, adding a file
 *       to them) has it alone ({@link #all}).
 * </ul>
 *
 * <p>They are Postgres' advisory locks: given in the order they are asked for, so a busy resource
 * never keeps the second kind waiting forever, and gone with the transaction. Taken before the
 * resource is read, as whoever had the list alone may have changed it.
 */
@Component
@RequiredArgsConstructor
public class RecordLocks {

  private final JdbcTemplate jdbc;

  /** To change single records, along with others that do. */
  public void one(UUID resourceId) {
    jdbc.query(
        "SELECT pg_advisory_xact_lock_shared(hashtextextended(?, 0))",
        row -> {},
        resourceId.toString());
  }

  /** To have all the records still, with nobody else changing them. */
  public void all(UUID resourceId) {
    jdbc.query(
        "SELECT pg_advisory_xact_lock(hashtextextended(?, 0))", row -> {}, resourceId.toString());
  }

  /** To look for these values of unique fields and save them before anyone else does. */
  public void values(UUID resourceId, Collection<String> values) {
    // Always in the same order, or two records that share two values would wait for each other.
    List<String> ordered = values.stream().distinct().sorted().toList();
    for (String value : ordered) {
      jdbc.query(
          "SELECT pg_advisory_xact_lock(hashtextextended(?, 1))",
          row -> {},
          resourceId + "/" + value);
    }
  }
}
