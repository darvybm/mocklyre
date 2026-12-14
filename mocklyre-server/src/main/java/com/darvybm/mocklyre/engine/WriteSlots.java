package com.darvybm.mocklyre.engine;

import java.util.UUID;
import java.util.concurrent.Semaphore;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * How many changes to one resource's records go on at once: half the database's connections. The
 * rest wait here, before their transaction begins, where they hold none. Without this, a resource
 * many clients write to takes every connection and the other projects stop answering.
 */
@Component
class WriteSlots {

  /** Shared out by the resource's id: a fixed number, whatever the resources. */
  private final Semaphore[] slots = new Semaphore[1024];

  WriteSlots(@Value("${spring.datasource.hikari.maximum-pool-size:10}") int connections) {
    for (int i = 0; i < slots.length; i++) {
      // Fair, so nobody waits forever behind those that keep arriving.
      slots[i] = new Semaphore(Math.max(1, connections / 2), true);
    }
  }

  <T> T run(UUID resourceId, Supplier<T> change) {
    Semaphore own = slots[Math.floorMod(resourceId.hashCode(), slots.length)];
    own.acquireUninterruptibly();
    try {
      return change.get();
    } finally {
      own.release();
    }
  }
}
