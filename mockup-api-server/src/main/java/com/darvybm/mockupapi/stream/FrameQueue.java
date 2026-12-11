package com.darvybm.mockupapi.stream;

import java.util.ArrayDeque;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;

/**
 * The events waiting for one client, at most so many: when a client reads slower than the stream
 * sends, the oldest go, so a slow reader never holds the stream back nor fills the memory.
 */
final class FrameQueue {

  private final int capacity;
  private final ArrayDeque<Frame> frames;
  private final ReentrantLock lock = new ReentrantLock();
  private final Condition ready = lock.newCondition();
  private long dropped;
  private boolean closed;

  FrameQueue(int capacity) {
    this.capacity = capacity;
    this.frames = new ArrayDeque<>(Math.min(capacity, 64));
  }

  /** Adds an event, dropping the oldest when full. */
  void offer(Frame frame) {
    lock.lock();
    try {
      if (closed) {
        return;
      }
      if (frames.size() >= capacity) {
        frames.pollFirst();
        dropped++;
      }
      frames.addLast(frame);
      ready.signal();
    } finally {
      lock.unlock();
    }
  }

  /**
   * Waits up to a while for events and moves up to max of them to the list.
   *
   * @return false once closed and empty
   */
  boolean take(List<Frame> into, int max, long timeoutMillis) throws InterruptedException {
    lock.lock();
    try {
      long left = TimeUnit.MILLISECONDS.toNanos(timeoutMillis);
      while (frames.isEmpty() && !closed && left > 0) {
        left = ready.awaitNanos(left);
      }
      for (int i = 0; i < max && !frames.isEmpty(); i++) {
        into.add(frames.pollFirst());
      }
      return !(closed && frames.isEmpty() && into.isEmpty());
    } finally {
      lock.unlock();
    }
  }

  /** Stops taking events and wakes whoever waits for them. */
  void close() {
    lock.lock();
    try {
      closed = true;
      ready.signalAll();
    } finally {
      lock.unlock();
    }
  }

  boolean closed() {
    lock.lock();
    try {
      return closed;
    } finally {
      lock.unlock();
    }
  }

  long dropped() {
    lock.lock();
    try {
      return dropped;
    } finally {
      lock.unlock();
    }
  }
}
