package com.darvybm.mockupapi.stream;

import com.darvybm.mockupapi.dto.response.StreamClientDetailResponse;
import com.darvybm.mockupapi.dto.response.StreamClientEvent;
import com.darvybm.mockupapi.dto.response.StreamClientRecentEvent;
import com.darvybm.mockupapi.dto.response.StreamClientResponse;
import com.darvybm.mockupapi.dto.response.StreamClientSubscription;
import com.darvybm.mockupapi.model.enums.StreamChannel;
import com.darvybm.mockupapi.model.enums.StreamChaosKind;
import com.darvybm.mockupapi.model.enums.StreamClientEventKind;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import org.jspecify.annotations.Nullable;

/**
 * A client connected to a stream: what it asked for, the events waiting for it, and what happened
 * to its connection. Its connection writes from its own thread; the stream only offers events.
 */
final class StreamClient {

  /** Events that may wait for a client before the oldest go. */
  static final int QUEUE = 2048;

  static final int HISTORY = 50;
  static final int RECENT = 50;

  /** Closes the client's connection: a WebSocket with this code and reason, SSE by ending it. */
  interface Closer {
    void close(int code, String reason);
  }

  /** WebSocket close codes: normal, going away, policy violation, and our token expired. */
  static final int NORMAL = 1000;

  static final int GOING_AWAY = 1001;
  static final int POLICY = 1008;
  static final int TOKEN_EXPIRED = 4001;

  final String id;
  final String address;
  final String agent;
  final StreamChannel channel;
  final Instant connectedAt;
  final FrameQueue queue = new FrameQueue(QUEUE);
  final AtomicLong received;

  private final ArrayDeque<StreamClientEvent> history;
  private final ArrayDeque<Frame> recent = new ArrayDeque<>(RECENT);
  private volatile Set<String> sources;
  private volatile Set<String> types = Set.of();
  private volatile boolean paused;
  private volatile @Nullable Closer closer;
  private volatile boolean gone;

  /** When chaos drops it or ends its token; null while that chaos is off. */
  volatile @Nullable Instant dropAt;

  volatile @Nullable Instant expiresAt;

  StreamClient(
      String id,
      String address,
      String agent,
      StreamChannel channel,
      Instant connectedAt,
      Set<String> sources,
      @Nullable Earlier earlier) {
    this.id = id;
    this.address = address;
    this.agent = agent;
    this.channel = channel;
    this.connectedAt = connectedAt;
    this.sources = Set.copyOf(sources);
    this.history = earlier == null ? new ArrayDeque<>() : new ArrayDeque<>(earlier.history());
    this.received = new AtomicLong(earlier == null ? 0 : earlier.received());
    note(
        connectedAt,
        earlier == null ? StreamClientEventKind.CONNECTED : StreamClientEventKind.RECONNECTED,
        null);
  }

  /** What is kept of a client that dropped, for when it comes back: as the same client. */
  record Earlier(String id, List<StreamClientEvent> history, long received, Instant droppedAt) {}

  Earlier earlier(Instant droppedAt) {
    synchronized (history) {
      return new Earlier(id, List.copyOf(history), received.get(), droppedAt);
    }
  }

  void attach(Closer closer) {
    this.closer = closer;
  }

  /** Whether the client wants this event: not paused, and of the sources and types it asked for. */
  boolean wants(Frame frame) {
    if (paused) {
      return false;
    }
    Set<String> own = sources;
    if (!own.isEmpty() && (frame.source() == null || !own.contains(frame.source()))) {
      return false;
    }
    Set<String> kinds = types;
    return kinds.isEmpty() || (frame.type() != null && kinds.contains(frame.type()));
  }

  void offer(Frame frame) {
    if (wants(frame)) {
      queue.offer(frame);
    }
  }

  /** Counts an event written to the client and keeps it among the last ones. */
  void delivered(Frame frame) {
    received.incrementAndGet();
    synchronized (recent) {
      if (recent.size() >= RECENT) {
        recent.pollFirst();
      }
      recent.addLast(frame);
    }
  }

  void subscribe(Set<String> sources, Set<String> types, Instant at) {
    this.sources = Set.copyOf(sources);
    this.types = Set.copyOf(types);
    note(at, StreamClientEventKind.SUBSCRIBED, null);
  }

  void pause(boolean paused, Instant at) {
    if (this.paused != paused) {
      this.paused = paused;
      note(at, paused ? StreamClientEventKind.PAUSED : StreamClientEventKind.RESUMED, null);
    }
  }

  void note(Instant at, StreamClientEventKind kind, @Nullable StreamChaosKind chaos) {
    synchronized (history) {
      if (history.size() >= HISTORY) {
        history.pollFirst();
      }
      history.addLast(new StreamClientEvent(at, kind, chaos));
    }
  }

  /** Ends the connection; the client is gone once its connection notices. */
  void close(int code, String reason) {
    gone = true;
    queue.close();
    Closer own = closer;
    if (own != null) {
      own.close(code, reason);
    }
  }

  boolean gone() {
    return gone;
  }

  StreamClientResponse summary() {
    return new StreamClientResponse(id, address, agent, connectedAt, received.get());
  }

  StreamClientDetailResponse detail() {
    List<StreamClientEvent> events;
    synchronized (history) {
      events = new ArrayList<>(history);
    }
    List<Frame> last;
    synchronized (recent) {
      last = new ArrayList<>(recent);
    }
    List<StreamClientEvent> newestFirst = events.reversed();
    List<StreamClientRecentEvent> received =
        last.reversed().stream()
            .map(frame -> new StreamClientRecentEvent(frame.at(), frame.event()))
            .toList();
    return new StreamClientDetailResponse(
        id,
        address,
        agent,
        connectedAt,
        this.received.get(),
        channel == StreamChannel.WEBSOCKET
            ? new StreamClientSubscription(List.copyOf(sources), List.copyOf(types))
            : null,
        newestFirst,
        received);
  }
}
