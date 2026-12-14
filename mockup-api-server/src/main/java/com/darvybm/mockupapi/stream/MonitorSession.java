package com.darvybm.mockupapi.stream;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;

/**
 * A console watching streams over Server-Sent Events: batches of events, a count each second and
 * what happens to connections. Messages wait in a short queue its own thread writes from; a console
 * that cannot keep up loses the oldest, never holding back the streams.
 */
public final class MonitorSession {

  static final int QUEUE = 256;
  static final long HEARTBEAT_MS = 15_000;

  private final ArrayDeque<byte[]> messages = new ArrayDeque<>();
  private final ReentrantLock lock = new ReentrantLock();
  private final Condition ready = lock.newCondition();
  private boolean closed;

  /** Queues one Server-Sent Event, with its name and JSON data. */
  void send(String event, String data) {
    byte[] message =
        ("event: " + event + "\ndata: " + data + "\n\n").getBytes(StandardCharsets.UTF_8);
    lock.lock();
    try {
      if (closed) {
        return;
      }
      if (messages.size() >= QUEUE) {
        messages.pollFirst();
      }
      messages.addLast(message);
      ready.signal();
    } finally {
      lock.unlock();
    }
  }

  /** Writes what comes until the console leaves or the session closes. */
  public void run(OutputStream out) throws IOException {
    out.write("retry: 3000\n: connected\n\n".getBytes(StandardCharsets.UTF_8));
    out.flush();
    List<byte[]> taken = new ArrayList<>();
    while (true) {
      taken.clear();
      lock.lock();
      try {
        long left = TimeUnit.MILLISECONDS.toNanos(HEARTBEAT_MS);
        while (messages.isEmpty() && !closed && left > 0) {
          left = ready.awaitNanos(left);
        }
        if (closed) {
          return;
        }
        taken.addAll(messages);
        messages.clear();
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        return;
      } finally {
        lock.unlock();
      }
      if (taken.isEmpty()) {
        out.write(": ping\n\n".getBytes(StandardCharsets.UTF_8));
      } else {
        for (byte[] message : taken) {
          out.write(message);
        }
      }
      out.flush();
    }
  }

  void close() {
    lock.lock();
    try {
      closed = true;
      ready.signalAll();
    } finally {
      lock.unlock();
    }
  }
}
