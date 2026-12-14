package com.darvybm.mocklyre.service;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.LongSupplier;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * The next whole-number id and the next position of a list, for records created at once. The
 * largest in the database is not enough: it leaves out those being saved, so each would get the
 * same. The numbers given are remembered until their transactions end; after that the database has
 * them, and an id freed by deleting the last record is given again, as when there is no rush.
 *
 * <p>The unique index on the ids has the last word, for a server started next to this one.
 */
@Component
class RecordNumbers {

  /** The last numbers given for a list while someone is saving a record in it. */
  private static final class Given {
    final ReentrantLock lock = new ReentrantLock();
    long key;
    long position;
    int users;
  }

  private final Map<UUID, Given> lists = new ConcurrentHashMap<>();

  /**
   * @param stored the largest in the database, or 0
   */
  long nextKey(UUID dataset, LongSupplier stored) {
    Given given = use(dataset);
    given.lock.lock();
    try {
      given.key = Math.max(given.key, stored.getAsLong()) + 1;
      return given.key;
    } finally {
      given.lock.unlock();
    }
  }

  /**
   * @param stored the largest in the database, or 0
   */
  long nextPosition(UUID dataset, LongSupplier stored) {
    Given given = use(dataset);
    given.lock.lock();
    try {
      given.position = Math.max(given.position, stored.getAsLong()) + 1;
      return given.position;
    } finally {
      given.lock.unlock();
    }
  }

  /** How many lists are remembered now. */
  int size() {
    return lists.size();
  }

  /** The numbers of a list, kept until the transaction ends. */
  private Given use(UUID dataset) {
    Given given =
        lists.compute(
            dataset,
            (id, current) -> {
              Given kept = current == null ? new Given() : current;
              kept.users++;
              return kept;
            });
    if (TransactionSynchronizationManager.isSynchronizationActive()) {
      TransactionSynchronizationManager.registerSynchronization(
          new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
              release(dataset);
            }
          });
    } else {
      release(dataset);
    }
    return given;
  }

  private void release(UUID dataset) {
    lists.computeIfPresent(dataset, (id, current) -> --current.users == 0 ? null : current);
  }
}
