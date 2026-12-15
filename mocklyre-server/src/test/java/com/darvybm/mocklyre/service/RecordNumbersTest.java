package com.darvybm.mocklyre.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

class RecordNumbersTest {

  private final RecordNumbers numbers = new RecordNumbers();
  private final UUID list = UUID.randomUUID();

  @AfterEach
  void tearDown() {
    if (TransactionSynchronizationManager.isSynchronizationActive()) {
      TransactionSynchronizationManager.clearSynchronization();
    }
  }

  private static void end() {
    List<TransactionSynchronization> all = TransactionSynchronizationManager.getSynchronizations();
    TransactionSynchronizationManager.clearSynchronization();
    all.forEach(one -> one.afterCompletion(TransactionSynchronization.STATUS_COMMITTED));
  }

  @Test
  void givesEachItsOwnWhileTheOthersAreNotSavedYet() {
    TransactionSynchronizationManager.initSynchronization();

    assertThat(numbers.nextKey(list, () -> 7)).isEqualTo(8);
    assertThat(numbers.nextKey(list, () -> 7)).isEqualTo(9);
    // One saved meanwhile with an id of its own.
    assertThat(numbers.nextKey(list, () -> 20)).isEqualTo(21);
    assertThat(numbers.nextPosition(list, () -> 3)).isEqualTo(4);
    assertThat(numbers.nextPosition(list, () -> 3)).isEqualTo(5);
    assertThat(numbers.nextKey(UUID.randomUUID(), () -> 1)).isEqualTo(2);
    end();
  }

  @Test
  void forgetsTheListOnceAllAreSaved() {
    TransactionSynchronizationManager.initSynchronization();
    numbers.nextKey(list, () -> 7);
    numbers.nextPosition(list, () -> 7);
    assertThat(numbers.size()).isEqualTo(1);
    end();

    assertThat(numbers.size()).isZero();
    // The last record was deleted: its id is free, as it has always been.
    assertThat(numbers.nextKey(list, () -> 7)).isEqualTo(8);
  }
}
