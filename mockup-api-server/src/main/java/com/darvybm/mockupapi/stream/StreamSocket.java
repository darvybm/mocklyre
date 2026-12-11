package com.darvybm.mockupapi.stream;

import jakarta.websocket.CloseReason;
import jakarta.websocket.Endpoint;
import jakarta.websocket.EndpointConfig;
import jakarta.websocket.MessageHandler;
import jakarta.websocket.RemoteEndpoint;
import jakarta.websocket.Session;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;

/**
 * One WebSocket client of a stream. Its events are written from a virtual thread of its own, which
 * pings it while there is nothing to send; what it sends is read as subscribe, pause and resume
 * messages.
 */
final class StreamSocket extends Endpoint {

  private final LiveStream stream;
  private final StreamHub hub;
  private final String address;
  private final String agent;
  private final Set<String> sources;
  private volatile @Nullable StreamClient client;

  StreamSocket(
      LiveStream stream, StreamHub hub, String address, String agent, Set<String> sources) {
    this.stream = stream;
    this.hub = hub;
    this.address = address;
    this.agent = agent;
    this.sources = sources;
  }

  @Override
  public void onOpen(Session session, EndpointConfig config) {
    StreamClient own = stream.connect(address, agent, sources, hub.now());
    client = own;
    own.attach((code, reason) -> close(session, code, reason));
    session.addMessageHandler(
        String.class, (MessageHandler.Whole<String>) text -> message(own, session, text));
    Thread.ofVirtual().name("stream-ws-" + own.id).start(() -> write(own, session));
  }

  private void write(StreamClient own, Session session) {
    RemoteEndpoint.Basic remote = session.getBasicRemote();
    List<Frame> batch = new ArrayList<>(StreamFilter.BATCH);
    try {
      while (session.isOpen() && !own.gone()) {
        batch.clear();
        if (!own.queue.take(batch, StreamFilter.BATCH, StreamFilter.HEARTBEAT_MS)) {
          break;
        }
        if (batch.isEmpty()) {
          remote.sendPing(ByteBuffer.allocate(0));
          continue;
        }
        StreamFilter.holdWhileStalled(stream);
        for (Frame frame : batch) {
          if (frame.parts() == null) {
            remote.sendText(frame.text());
          } else {
            // SPLIT: one message in two fragments.
            remote.sendText(frame.parts()[0], false);
            remote.sendText(frame.parts()[1], true);
          }
          own.delivered(frame);
        }
      }
    } catch (IOException | IllegalStateException e) {
      // The client left, or the session closed while writing.
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    } finally {
      stream.disconnected(own, null);
      if (session.isOpen()) {
        close(session, StreamClient.NORMAL, "");
      }
    }
  }

  /** {"type": "subscribe", "entities": [...], "types": [...]}, {"type": "pause"} or "resume". */
  private void message(StreamClient own, Session session, String text) {
    JsonNode node;
    try {
      node = hub.mapper().readTree(text);
    } catch (JacksonException e) {
      node = null;
    }
    JsonNode type = node == null || !node.isObject() ? null : node.get("type");
    String kind = type != null && type.isString() ? type.asString() : "";
    switch (kind) {
      case "subscribe" ->
          own.subscribe(names(node.get("entities")), names(node.get("types")), hub.now());
      case "pause" -> own.pause(true, hub.now());
      case "resume" -> own.pause(false, hub.now());
      default -> {
        own.close(
            StreamClient.POLICY,
            "Unknown message: send {\"type\": \"subscribe\" | \"pause\" | \"resume\"}");
        stream.disconnected(own, null);
      }
    }
  }

  private static Set<String> names(@Nullable JsonNode node) {
    Set<String> names = new LinkedHashSet<>();
    if (node != null && node.isArray()) {
      node.forEach(item -> {
        if (item.isString() && !item.asString().isBlank()) {
          names.add(item.asString().strip());
        }
      });
    }
    return names;
  }

  @Override
  public void onClose(Session session, CloseReason reason) {
    StreamClient own = client;
    if (own != null) {
      own.queue.close();
      stream.disconnected(own, null);
    }
  }

  @Override
  public void onError(Session session, Throwable error) {
    StreamClient own = client;
    if (own != null) {
      own.queue.close();
    }
  }

  private static void close(Session session, int code, String reason) {
    try {
      // Close reasons are at most 123 bytes.
      String text = reason.length() > 120 ? reason.substring(0, 120) : reason;
      session.close(new CloseReason(CloseReason.CloseCodes.getCloseCode(code), text));
    } catch (IOException | IllegalStateException e) {
      // Already closed.
    }
  }
}
