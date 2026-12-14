package com.darvybm.mocklyre.service;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BinaryOperator;
import java.util.function.Consumer;
import lombok.extern.slf4j.Slf4j;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Counts kept in memory until they are saved together, so counting a request costs its mock nothing
 * however many there are. What was not saved yet is lost if the server is killed: the last seconds
 * of a statistic.
 *
 * @param <K> what is counted
 * @param <V> its count
 */
@Slf4j
class PendingCounts<K, V> {

  private final Map<K, V> counted = new ConcurrentHashMap<>();
  private final TransactionTemplate transactions;
  private final BinaryOperator<V> sum;
  private final Consumer<Map<K, V>> save;

  /**
   * @param save adds the counts to the saved ones, inside a transaction
   */
  PendingCounts(TransactionTemplate transactions, BinaryOperator<V> sum, Consumer<Map<K, V>> save) {
    this.transactions = transactions;
    this.sum = sum;
    this.save = save;
  }

  void add(K key, V count) {
    counted.merge(key, count, sum);
  }

  /** Saves what was counted since the last time; if it cannot, it is saved with the next ones. */
  void flush() {
    Map<K, V> taken = new ConcurrentHashMap<>();
    for (K key : counted.keySet()) {
      V count = counted.remove(key);
      if (count != null) {
        taken.put(key, count);
      }
    }
    if (taken.isEmpty()) {
      return;
    }
    try {
      transactions.executeWithoutResult(status -> save.accept(taken));
    } catch (RuntimeException e) {
      taken.forEach(this::add);
      log.warn("Could not save what was counted", e);
    }
  }
}
