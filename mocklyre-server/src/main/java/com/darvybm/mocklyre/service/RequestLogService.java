package com.darvybm.mocklyre.service;

import com.darvybm.mocklyre.dto.response.NameValue;
import com.darvybm.mocklyre.dto.response.RequestLogResponse;
import com.darvybm.mocklyre.dto.response.RequestLogSummaryResponse;
import com.darvybm.mocklyre.engine.MockRequestHandledEvent;
import com.darvybm.mocklyre.exception.ResourceNotFoundException;
import com.darvybm.mocklyre.model.entity.RequestLog;
import com.darvybm.mocklyre.model.entity.User;
import com.darvybm.mocklyre.repository.RequestLogFilter;
import com.darvybm.mocklyre.repository.RequestLogRepository;
import com.darvybm.mocklyre.repository.RequestLogRow;
import jakarta.persistence.EntityManager;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * The inspector: records the requests each project's mock API answers, keeps the latest ones (see
 * {@link RequestLogStore}) and serves them to their owner, live or on demand.
 */
@Service
@RequiredArgsConstructor
public class RequestLogService {

  /** What the database takes at most. */
  private static final int MAX_PATH_CHARS = 2048;

  private static final int MAX_METHOD_CHARS = 10;

  /** Bodies are cut to this many characters. */
  public static final int MAX_BODY_CHARS = 64 * 1024;

  static final String MASK = "••••";

  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final TypeReference<List<List<String>>> PAIRS = new TypeReference<>() {};
  private static final Set<String> CREDENTIAL_HEADERS =
      Set.of("authorization", "proxy-authorization", "cookie", "set-cookie");
  private static final List<String> CREDENTIAL_HINTS =
      List.of("key", "token", "secret", "password", "session");

  private final RequestLogRepository logs;
  private final RequestLogStore store;
  private final EntityManager entities;
  private final ProjectService projectService;
  private final InspectorStream stream;

  /**
   * Pushes the request to open inspectors and leaves it to be saved with others. It runs while the
   * mock answers, so it does not touch the database.
   */
  public void record(MockRequestHandledEvent event) {
    UUID projectId = Objects.requireNonNull(event.projectId());
    Set<String> secrets = new HashSet<>(CREDENTIAL_HEADERS);
    event.keyHeaders().forEach(name -> secrets.add(name.toLowerCase(Locale.ROOT)));

    Body request = Body.of(event.request().body());
    Body response = Body.of(event.response().body());
    RequestLog log =
        RequestLog.builder()
            .projectId(projectId)
            .endpointId(event.endpointId())
            .responseId(event.responseId())
            .endpointName(event.answeredBy())
            .responseName(event.responseName())
            .method(cut(event.method(), MAX_METHOD_CHARS))
            .path(Body.storable(cut(event.path(), MAX_PATH_CHARS)))
            .query(write(queryPairs(event.request().query())))
            .requestHeaders(write(headerPairs(event.request().headers(), secrets)))
            .requestBody(request.text())
            .requestBodyTruncated(request.truncated())
            .status(event.status())
            .responseHeaders(write(headerPairs(event.response().headers(), secrets)))
            .responseBody(response.text())
            .responseBodyTruncated(response.truncated())
            .durationMs(event.durationMs())
            .handledAt(event.handledAt())
            .build();
    store.add(log);
    if (stream.subscribers(projectId) > 0) {
      stream.publish(projectId, summary(RequestLogRow.of(log)));
    }
  }

  /** The project's latest requests that match the filter, newest first. */
  public List<RequestLogSummaryResponse> list(UUID projectId, RequestLogFilter filter, User owner) {
    projectService.getOwnedProject(projectId, owner);
    store.flush(projectId);
    return entities
        .createQuery(filter.forProject(projectId, entities.getCriteriaBuilder()))
        .setMaxResults(RequestLogStore.KEEP)
        .getResultList()
        .stream()
        .map(RequestLogService::summary)
        .toList();
  }

  public RequestLogResponse get(UUID projectId, UUID logId, User owner) {
    projectService.getOwnedProject(projectId, owner);
    store.flush(projectId);
    RequestLog log =
        logs.findByIdAndProjectId(logId, projectId)
            .orElseThrow(() -> ResourceNotFoundException.of("Request", logId));
    return new RequestLogResponse(
        log.getId(),
        log.getMethod(),
        log.getPath(),
        queryString(read(log.getQuery())),
        log.getStatus(),
        log.getDurationMs(),
        log.getHandledAt(),
        log.getEndpointId(),
        log.getEndpointName(),
        log.getResponseName(),
        read(log.getQuery()),
        read(log.getRequestHeaders()),
        log.getRequestBody(),
        log.isRequestBodyTruncated(),
        read(log.getResponseHeaders()),
        log.getResponseBody(),
        log.isResponseBodyTruncated());
  }

  public void clear(UUID projectId, User owner) {
    projectService.getOwnedProject(projectId, owner);
    store.clear(projectId);
  }

  /** Opens a live stream of the project's new requests. */
  public SseEmitter subscribe(UUID projectId, User owner) {
    projectService.getOwnedProject(projectId, owner);
    return stream.subscribe(projectId);
  }

  private static RequestLogSummaryResponse summary(RequestLogRow row) {
    return new RequestLogSummaryResponse(
        row.id(),
        row.method(),
        row.path(),
        queryString(read(row.query())),
        row.status(),
        row.durationMs(),
        row.handledAt(),
        row.endpointId(),
        row.endpointName(),
        row.responseName());
  }

  private static List<List<String>> headerPairs(HttpHeaders headers, Set<String> secrets) {
    List<List<String>> pairs = new ArrayList<>();
    headers.forEach((name, values) -> {
      for (String value : values) {
        pairs.add(List.of(name, isSecret(name, secrets) ? mask(value) : value));
      }
    });
    return pairs;
  }

  private static List<List<String>> queryPairs(Map<String, List<String>> query) {
    List<List<String>> pairs = new ArrayList<>();
    query.forEach((name, values) -> values.forEach(value -> pairs.add(List.of(name, value))));
    return pairs;
  }

  private static boolean isSecret(String name, Set<String> secrets) {
    String lower = name.toLowerCase(Locale.ROOT);
    return secrets.contains(lower) || CREDENTIAL_HINTS.stream().anyMatch(lower::contains);
  }

  /** Keeps the scheme ("Bearer") and the last 4 characters of long values, to tell them apart. */
  static String mask(String value) {
    String scheme = "";
    String secret = value;
    int space = value.indexOf(' ');
    if (space > 0) {
      scheme = value.substring(0, space + 1);
      secret = value.substring(space + 1);
    }
    return secret.length() < 12
        ? scheme + MASK
        : scheme + MASK + secret.substring(secret.length() - 4);
  }

  private static String queryString(List<NameValue> query) {
    return query.stream()
        .map(pair -> pair.value().isEmpty() ? pair.name() : pair.name() + "=" + pair.value())
        .collect(Collectors.joining("&"));
  }

  private static String cut(String text, int max) {
    return text.length() > max ? text.substring(0, max) : text;
  }

  private static String write(List<List<String>> pairs) {
    return JSON.writeValueAsString(pairs);
  }

  private static List<NameValue> read(String json) {
    return JSON.readValue(json, PAIRS).stream()
        .map(pair -> new NameValue(pair.get(0), pair.get(1)))
        .toList();
  }

  /** A body as it is kept: cut to {@link #MAX_BODY_CHARS}. */
  private record Body(@Nullable String text, boolean truncated) {

    static Body of(@Nullable String body) {
      return body == null
          ? new Body(null, false)
          : new Body(storable(cut(body, MAX_BODY_CHARS)), body.length() > MAX_BODY_CHARS);
    }

    /** Reads only what is kept: a list of records may take megabytes. */
    static Body of(byte[] body) {
      if (body.length == 0) {
        return new Body(null, false);
      }
      CharBuffer text = CharBuffer.allocate(Math.min(body.length, MAX_BODY_CHARS));
      boolean truncated =
          StandardCharsets.UTF_8
              .newDecoder()
              .onMalformedInput(CodingErrorAction.REPLACE)
              .decode(ByteBuffer.wrap(body), text, true)
              .isOverflow();
      return new Body(storable(text.flip().toString()), truncated);
    }

    /** PostgreSQL refuses a text with a null character. */
    static String storable(String text) {
      return text.replace('\0', '\uFFFD');
    }
  }
}
