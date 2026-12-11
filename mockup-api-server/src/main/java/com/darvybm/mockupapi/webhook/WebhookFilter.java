package com.darvybm.mockupapi.webhook;

import com.darvybm.mockupapi.controller.engine.MockRequestAdapter;
import com.darvybm.mockupapi.dto.request.WebhookPaths;
import com.darvybm.mockupapi.engine.CorsSupport;
import com.darvybm.mockupapi.engine.EngineErrors;
import com.darvybm.mockupapi.engine.EngineResponse;
import com.darvybm.mockupapi.engine.IncomingRequest;
import com.darvybm.mockupapi.engine.Resolution.ProjectContext;
import com.darvybm.mockupapi.model.enums.WebhookDeliveryOutcome;
import com.darvybm.mockupapi.model.enums.WebhookStatus;
import com.darvybm.mockupapi.service.WebhookService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.cors.CorsUtils;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * The webhooks' control endpoints, under {@code /m/{publicId}/_webhooks/{id}}: tests send, pause
 * and resume a webhook and read its deliveries, with the webhook's control key in {@code
 * X-Control-Key}.
 */
@Component
@Order(Ordered.LOWEST_PRECEDENCE - 20)
public class WebhookFilter extends OncePerRequestFilter {

  static final String CONTROL_KEY = "X-Control-Key";

  private static final Pattern CONTROL =
      Pattern.compile("^" + WebhookPaths.PREFIX + "/([^/]+)(/[^/]*)?/?$");
  private static final String CONTEXT = WebhookFilter.class.getName() + ".context";

  private final WebhookRuntime runtime;
  private final WebhookService service;
  private final WebhookStore store;
  private final WebhookJson json;
  private final MockRequestAdapter adapter;
  private final CorsSupport cors;
  private final EngineErrors errors;

  public WebhookFilter(
      WebhookRuntime runtime,
      WebhookService service,
      WebhookStore store,
      WebhookJson json,
      MockRequestAdapter adapter,
      CorsSupport cors,
      EngineErrors errors) {
    this.runtime = runtime;
    this.service = service;
    this.store = store;
    this.json = json;
    this.adapter = adapter;
    this.cors = cors;
    this.errors = errors;
  }

  /** Only paths under /_webhooks of a project that has webhooks; the rest go on as they were. */
  @Override
  protected boolean shouldNotFilter(HttpServletRequest request) {
    Optional<MockRequestAdapter.Target> target = adapter.target(request);
    if (target.isEmpty() || !WebhookPaths.reserved(target.get().path())) {
      return true;
    }
    Optional<ProjectContext> context = runtime.contextOf(target.get().publicId());
    context.ifPresent(found -> request.setAttribute(CONTEXT, found));
    return context.isEmpty();
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    ProjectContext context = (ProjectContext) request.getAttribute(CONTEXT);
    MockRequestAdapter.Target target = adapter.target(request).orElseThrow();
    IncomingRequest incoming = adapter.toIncoming(request, target.path(), new byte[0]);
    Matcher matched = CONTROL.matcher(target.path());
    String action = matched.matches() && matched.group(2) != null ? matched.group(2) : "";
    boolean reading = "/deliveries".equals(action);

    if (CorsUtils.isPreFlightRequest(request)) {
      HttpHeaders headers =
          cors.preflight(context, incoming.headers(), Set.of(reading ? "GET" : "POST", "OPTIONS"));
      adapter.write(new EngineResponse(204, headers, new byte[0]), response);
      return;
    }
    UUID id = matched.matches() ? uuid(matched.group(1)) : null;
    Optional<WebhookSetup> setup =
        id == null ? Optional.empty() : runtime.setup(target.publicId(), id);
    if (setup.isEmpty()) {
      fail(context, target, incoming, 404, "No webhook at " + target.path(), response);
      return;
    }
    if (!keyMatches(request.getHeader(CONTROL_KEY), setup.get().controlKey())) {
      fail(context, target, incoming, 401, "Missing or invalid " + CONTROL_KEY, response);
      return;
    }
    String method = incoming.method();
    if (!List.of("/send", "/pause", "/resume", "/deliveries").contains(action)) {
      fail(context, target, incoming, 404, "No control endpoint at " + target.path(), response);
      return;
    }
    if (!(reading ? "GET" : "POST").equals(method)) {
      HttpHeaders allow = new HttpHeaders();
      allow.setAllow(Set.of(reading ? HttpMethod.GET : HttpMethod.POST));
      EngineResponse error =
          errors.error(
              405,
              reading ? "Deliveries are read with GET" : "The control endpoints take POST",
              context.errorFormat(),
              instance(target),
              allow);
      cors.apply(context, incoming.headers(), error.headers());
      adapter.write(error, response);
      return;
    }
    UUID projectId = setup.get().projectId();
    switch (action) {
      case "/send" ->
          json(context, incoming, 202, runtime.sendNow(projectId, id).summary(), response);
      case "/pause" -> {
        service.controlStatus(projectId, id, WebhookStatus.PAUSED);
        empty(context, incoming, response);
      }
      case "/resume" -> {
        service.controlStatus(projectId, id, WebhookStatus.ACTIVE);
        empty(context, incoming, response);
      }
      default -> {
        WebhookDeliveryOutcome outcome;
        try {
          String asked = request.getParameter("outcome");
          outcome = asked == null || asked.isBlank() ? null : WebhookDeliveryOutcome.valueOf(asked);
        } catch (IllegalArgumentException e) {
          fail(context, target, incoming, 400, "outcome must be OK, FAILED or RETRYING", response);
          return;
        }
        String q = request.getParameter("q");
        json(
            context,
            incoming,
            200,
            store.page(
                id,
                outcome,
                q == null ? "" : q.strip(),
                Math.max(0, number(request.getParameter("page"), 0)),
                Math.clamp(number(request.getParameter("size"), 20), 1, 100)),
            response);
      }
    }
  }

  private static @Nullable UUID uuid(String text) {
    try {
      return UUID.fromString(text);
    } catch (IllegalArgumentException e) {
      return null;
    }
  }

  private static int number(@Nullable String text, int fallback) {
    try {
      return text == null ? fallback : Integer.parseInt(text.strip());
    } catch (NumberFormatException e) {
      return fallback;
    }
  }

  private static boolean keyMatches(@Nullable String provided, String expected) {
    return provided != null
        && MessageDigest.isEqual(
            provided.getBytes(StandardCharsets.UTF_8), expected.getBytes(StandardCharsets.UTF_8));
  }

  private static String instance(MockRequestAdapter.Target target) {
    return "/m/" + target.publicId() + target.path();
  }

  private void json(
      ProjectContext context,
      IncomingRequest incoming,
      int status,
      Object body,
      HttpServletResponse response)
      throws IOException {
    HttpHeaders headers = new HttpHeaders();
    headers.setContentType(MediaType.APPLICATION_JSON);
    cors.apply(context, incoming.headers(), headers);
    adapter.write(
        new EngineResponse(status, headers, json.write(body).getBytes(StandardCharsets.UTF_8)),
        response);
  }

  private void empty(ProjectContext context, IncomingRequest incoming, HttpServletResponse response)
      throws IOException {
    HttpHeaders headers = new HttpHeaders();
    cors.apply(context, incoming.headers(), headers);
    adapter.write(new EngineResponse(204, headers, new byte[0]), response);
  }

  private void fail(
      ProjectContext context,
      MockRequestAdapter.Target target,
      IncomingRequest incoming,
      int status,
      String message,
      HttpServletResponse response)
      throws IOException {
    EngineResponse error =
        errors.error(status, message, context.errorFormat(), instance(target), new HttpHeaders());
    cors.apply(context, incoming.headers(), error.headers());
    adapter.write(error, response);
  }
}
