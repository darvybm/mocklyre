package com.darvybm.mockupapi.stream;

import com.darvybm.mockupapi.controller.engine.MockRequestAdapter;
import com.darvybm.mockupapi.engine.AuthVerifier;
import com.darvybm.mockupapi.engine.CorsSupport;
import com.darvybm.mockupapi.engine.EngineErrors;
import com.darvybm.mockupapi.engine.EngineResponse;
import com.darvybm.mockupapi.engine.IncomingRequest;
import com.darvybm.mockupapi.engine.Resolution.ProjectContext;
import com.darvybm.mockupapi.model.enums.StreamChannel;
import com.darvybm.mockupapi.model.enums.StreamStatus;
import com.darvybm.mockupapi.service.StreamService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletOutputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.websocket.server.ServerContainer;
import jakarta.websocket.server.ServerEndpointConfig;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.cors.CorsUtils;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;

/**
 * Answers the streams of the mock APIs, ahead of the endpoints and resources at the same path:
 * Server-Sent Events written from the request's own (virtual) thread, WebSocket upgraded by hand,
 * and the control endpoints under {@code /_control}, keyed by the stream's control key.
 */
@Component
@Order(Ordered.LOWEST_PRECEDENCE - 10)
public class StreamFilter extends OncePerRequestFilter {

  static final String CONTROL_KEY = "X-Control-Key";
  static final long HEARTBEAT_MS = 15_000;
  static final int BATCH = 256;

  private static final String MATCH = StreamFilter.class.getName() + ".match";
  private static final Pattern SOURCE_STATE = Pattern.compile("^/sources/([^/]+)/state$");
  private static final byte[] PING = ": ping\n\n".getBytes(StandardCharsets.UTF_8);

  private final StreamHub hub;
  private final StreamService service;
  private final MockRequestAdapter adapter;
  private final AuthVerifier auth;
  private final CorsSupport cors;
  private final EngineErrors errors;

  public StreamFilter(
      StreamHub hub,
      StreamService service,
      MockRequestAdapter adapter,
      AuthVerifier auth,
      CorsSupport cors,
      EngineErrors errors) {
    this.hub = hub;
    this.service = service;
    this.adapter = adapter;
    this.auth = auth;
    this.cors = cors;
    this.errors = errors;
  }

  @Override
  protected boolean shouldNotFilter(HttpServletRequest request) {
    Optional<StreamHub.Match> match =
        adapter.target(request).flatMap(target -> hub.match(target.publicId(), target.path()));
    match.ifPresent(found -> request.setAttribute(MATCH, found));
    return match.isEmpty();
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    StreamHub.Match match = (StreamHub.Match) request.getAttribute(MATCH);
    LiveStream stream = match.stream();
    Plan plan = stream.plan();
    String path = adapter.target(request).map(MockRequestAdapter.Target::path).orElse("/");
    IncomingRequest incoming = adapter.toIncoming(request, path, new byte[0]);
    boolean control = match.control() != null;

    if (CorsUtils.isPreFlightRequest(request)) {
      HttpHeaders headers =
          cors.preflight(
              plan.context(),
              incoming.headers(),
              control ? Set.of("POST", "OPTIONS") : Set.of("GET", "OPTIONS"));
      write(new EngineResponse(204, headers, new byte[0]), response);
      return;
    }
    if (control) {
      control(stream, match.control(), request, response, incoming);
      return;
    }

    boolean upgrade = "websocket".equalsIgnoreCase(request.getHeader(HttpHeaders.UPGRADE));
    if (!"GET".equals(incoming.method())) {
      HttpHeaders allow = new HttpHeaders();
      allow.setAllow(Set.of(org.springframework.http.HttpMethod.GET));
      fail(plan, incoming, 405, "A stream is read with GET", allow, response);
      return;
    }
    Optional<AuthVerifier.Rejection> rejected = auth.verify(plan.auth(), incoming);
    if (rejected.isPresent()) {
      HttpHeaders challenge = new HttpHeaders();
      if (rejected.get().challenge() != null) {
        challenge.set(HttpHeaders.WWW_AUTHENTICATE, rejected.get().challenge());
      }
      fail(plan, incoming, 401, rejected.get().message(), challenge, response);
      return;
    }
    if (plan.channel() == StreamChannel.WEBSOCKET && !upgrade) {
      HttpHeaders headers = new HttpHeaders();
      headers.set(HttpHeaders.UPGRADE, "websocket");
      headers.set(HttpHeaders.CONNECTION, "Upgrade");
      fail(
          plan,
          incoming,
          426,
          "This stream speaks WebSocket: connect with ws://",
          headers,
          response);
      return;
    }
    if (plan.channel() == StreamChannel.SSE && upgrade) {
      fail(
          plan,
          incoming,
          400,
          "This stream speaks Server-Sent Events, not WebSocket",
          new HttpHeaders(),
          response);
      return;
    }

    String address = addressOf(request);
    String agent = Optional.ofNullable(request.getHeader(HttpHeaders.USER_AGENT)).orElse("unknown");
    int refusal = stream.refusal(address, agent, hub.now());
    if (refusal > 0) {
      HttpHeaders headers = new HttpHeaders();
      if (refusal == 503 || refusal == 429) {
        headers.set(HttpHeaders.RETRY_AFTER, "5");
      }
      fail(
          plan,
          incoming,
          refusal,
          "Connection refused, as the stream's chaos asks",
          headers,
          response);
      return;
    }
    Duration handshake = stream.handshake();
    if (!handshake.isZero()) {
      try {
        Thread.sleep(handshake);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        return;
      }
    }
    Set<String> sources = entities(incoming.query().get("entities"));
    if (upgrade) {
      socket(stream, request, response, incoming, address, agent, sources);
    } else {
      sse(stream, request, response, incoming, address, agent, sources);
    }
  }

  // ------------------------------------------------------------------ Server-Sent Events

  private void sse(
      LiveStream stream,
      HttpServletRequest request,
      HttpServletResponse response,
      IncomingRequest incoming,
      String address,
      String agent,
      Set<String> sources)
      throws IOException {
    HttpHeaders headers = new HttpHeaders();
    cors.apply(stream.plan().context(), incoming.headers(), headers);
    headers.forEach((name, values) -> values.forEach(value -> response.addHeader(name, value)));
    response.setStatus(200);
    response.setContentType(MediaType.TEXT_EVENT_STREAM_VALUE);
    response.setCharacterEncoding("UTF-8");
    response.setHeader(HttpHeaders.CACHE_CONTROL, "no-cache");
    response.setHeader("X-Accel-Buffering", "no");
    ServletOutputStream out = response.getOutputStream();

    StreamClient client = stream.connect(address, agent, sources, hub.now());
    try {
      out.write("retry: 3000\n\n".getBytes(StandardCharsets.UTF_8));
      long resumedTo = -1;
      Long lastSeq = lastEventId(request.getHeader("Last-Event-ID"));
      if (lastSeq != null) {
        for (Frame frame : stream.since(lastSeq)) {
          if (client.wants(frame)) {
            writeSse(out, frame);
            client.delivered(frame);
          }
          resumedTo = Math.max(resumedTo, frame.seq());
        }
      }
      out.flush();
      List<Frame> batch = new ArrayList<>(BATCH);
      while (!client.gone()) {
        batch.clear();
        if (!client.queue.take(batch, BATCH, HEARTBEAT_MS)) {
          break;
        }
        if (batch.isEmpty()) {
          out.write(PING);
          out.flush();
          continue;
        }
        holdWhileStalled(stream);
        for (Frame frame : batch) {
          // Sent already while it caught up; a duplicate on purpose still goes.
          if (frame.seq() <= resumedTo
              && frame.chaos() != com.darvybm.mockupapi.model.enums.StreamChaosKind.DUPLICATES) {
            continue;
          }
          writeSse(out, frame);
          client.delivered(frame);
        }
        out.flush();
      }
    } catch (IOException e) {
      // The client left.
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    } finally {
      stream.disconnected(client, null);
    }
  }

  private static void writeSse(ServletOutputStream out, Frame frame) throws IOException {
    byte[][] writes = frame.sseWrites();
    out.write(writes[0]);
    if (writes.length > 1) {
      // SPLIT: the event reaches the client in two pieces.
      out.flush();
      out.write(writes[1]);
    }
  }

  /** Waits while SLOW_CONSUMER holds the writes back. */
  static void holdWhileStalled(LiveStream stream) throws InterruptedException {
    Instant now = Instant.now();
    Instant until = stream.stalledUntil();
    if (now.isBefore(until)) {
      Thread.sleep(Duration.between(now, until));
    }
  }

  private static @Nullable Long lastEventId(@Nullable String header) {
    if (header == null || header.isBlank()) {
      return null;
    }
    try {
      return Long.parseLong(header.strip());
    } catch (NumberFormatException e) {
      return null;
    }
  }

  // ------------------------------------------------------------------ WebSocket

  private void socket(
      LiveStream stream,
      HttpServletRequest request,
      HttpServletResponse response,
      IncomingRequest incoming,
      String address,
      String agent,
      Set<String> sources)
      throws IOException, ServletException {
    ServerContainer container =
        (ServerContainer) request.getServletContext().getAttribute(ServerContainer.class.getName());
    if (container == null) {
      fail(
          stream.plan(),
          incoming,
          501,
          "WebSocket is not available on this server",
          new HttpHeaders(),
          response);
      return;
    }
    HttpHeaders headers = new HttpHeaders();
    cors.apply(stream.plan().context(), incoming.headers(), headers);
    headers.forEach((name, values) -> values.forEach(value -> response.addHeader(name, value)));
    StreamSocket endpoint = new StreamSocket(stream, hub, address, agent, sources);
    ServerEndpointConfig config =
        ServerEndpointConfig.Builder.create(StreamSocket.class, request.getRequestURI())
            .configurator(
                new ServerEndpointConfig.Configurator() {
                  @Override
                  public <T> T getEndpointInstance(Class<T> type) {
                    return type.cast(endpoint);
                  }
                })
            .build();
    try {
      container.upgradeHttpToWebSocket(request, response, config, Map.of());
    } catch (jakarta.websocket.DeploymentException e) {
      throw new ServletException(e);
    }
  }

  // ------------------------------------------------------------------ control endpoints

  private void control(
      LiveStream stream,
      String rest,
      HttpServletRequest request,
      HttpServletResponse response,
      IncomingRequest incoming)
      throws IOException {
    Plan plan = stream.plan();
    if (!keyMatches(request.getHeader(CONTROL_KEY), plan.controlKey())) {
      fail(plan, incoming, 401, "Missing or invalid " + CONTROL_KEY, new HttpHeaders(), response);
      return;
    }
    if (!"POST".equals(incoming.method())) {
      HttpHeaders allow = new HttpHeaders();
      allow.setAllow(Set.of(org.springframework.http.HttpMethod.POST));
      fail(plan, incoming, 405, "The control endpoints take POST", allow, response);
      return;
    }
    byte[] body = request.getInputStream().readNBytes(1024 * 1024 + 1);
    if (body.length > 1024 * 1024) {
      fail(plan, incoming, 413, "The body is over 1 MB", new HttpHeaders(), response);
      return;
    }
    Matcher state = SOURCE_STATE.matcher(rest);
    switch (rest) {
      case "/events" -> {
        Map<String, Object> event = hub.jsonObject(new String(body, StandardCharsets.UTF_8));
        if (event == null) {
          fail(
              plan,
              incoming,
              400,
              "The body must be a JSON object: the event to send",
              new HttpHeaders(),
              response);
          return;
        }
        int clients = stream.send(event);
        Map<String, Object> answer = new LinkedHashMap<>();
        answer.put("clients", clients);
        answer.put("sentAt", hub.now());
        json(plan, incoming, 202, answer, response);
      }
      case "/pause" -> {
        service.controlStatus(stream.id, StreamStatus.PAUSED);
        empty(plan, incoming, response);
      }
      case "/resume" -> {
        service.controlStatus(stream.id, StreamStatus.RUNNING);
        empty(plan, incoming, response);
      }
      case "/restart" -> {
        service.controlRestart(stream.id);
        empty(plan, incoming, response);
      }
      default -> {
        if (!state.matches()) {
          fail(plan, incoming, 404, "No control endpoint at " + rest, new HttpHeaders(), response);
          return;
        }
        String sourceId = java.net.URLDecoder.decode(state.group(1), StandardCharsets.UTF_8);
        if (!stream.hasSource(sourceId)) {
          fail(
              plan,
              incoming,
              404,
              "The stream has no source " + sourceId,
              new HttpHeaders(),
              response);
          return;
        }
        String name = stateName(new String(body, StandardCharsets.UTF_8));
        if (name == null || !stream.force(sourceId, name)) {
          fail(
              plan,
              incoming,
              400,
              "The body must be {\"state\": \"...\"}, one of the source's states",
              new HttpHeaders(),
              response);
          return;
        }
        empty(plan, incoming, response);
      }
    }
  }

  private @Nullable String stateName(String body) {
    try {
      JsonNode node = hub.mapper().readTree(body);
      JsonNode state = node == null ? null : node.get("state");
      return state != null && state.isString() ? state.asString() : null;
    } catch (JacksonException e) {
      return null;
    }
  }

  private static boolean keyMatches(@Nullable String provided, String expected) {
    return provided != null
        && MessageDigest.isEqual(
            provided.getBytes(StandardCharsets.UTF_8), expected.getBytes(StandardCharsets.UTF_8));
  }

  // ------------------------------------------------------------------ answers

  private void json(
      Plan plan, IncomingRequest incoming, int status, Object body, HttpServletResponse response)
      throws IOException {
    HttpHeaders headers = new HttpHeaders();
    headers.setContentType(MediaType.APPLICATION_JSON);
    cors.apply(plan.context(), incoming.headers(), headers);
    write(
        new EngineResponse(status, headers, hub.json(body).getBytes(StandardCharsets.UTF_8)),
        response);
  }

  private void empty(Plan plan, IncomingRequest incoming, HttpServletResponse response)
      throws IOException {
    HttpHeaders headers = new HttpHeaders();
    cors.apply(plan.context(), incoming.headers(), headers);
    write(new EngineResponse(204, headers, new byte[0]), response);
  }

  private void fail(
      Plan plan,
      IncomingRequest incoming,
      int status,
      String message,
      HttpHeaders extra,
      HttpServletResponse response)
      throws IOException {
    ProjectContext context = plan.context();
    EngineResponse error =
        errors.error(
            status,
            message,
            context.errorFormat(),
            "/m/" + plan.publicId() + incoming.path(),
            extra);
    cors.apply(context, incoming.headers(), error.headers());
    write(error, response);
  }

  private void write(EngineResponse answer, HttpServletResponse response) throws IOException {
    adapter.write(answer, response);
  }

  /** Where the client connects from: the first address a proxy passed on, or the peer's. */
  private static String addressOf(HttpServletRequest request) {
    String forwarded = request.getHeader("X-Forwarded-For");
    if (forwarded != null && !forwarded.isBlank()) {
      return forwarded.split(",")[0].strip();
    }
    return request.getRemoteAddr();
  }

  /** The sources asked for in ?entities=a,b; empty for all. */
  static Set<String> entities(@Nullable List<String> values) {
    Set<String> sources = new LinkedHashSet<>();
    if (values != null) {
      values.forEach(value ->
          Arrays.stream(value.split(","))
              .map(String::strip)
              .filter(id -> !id.isEmpty())
              .forEach(sources::add));
    }
    return sources;
  }
}
