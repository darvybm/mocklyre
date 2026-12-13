package com.darvybm.mocklyre.controller.engine;

import com.darvybm.mocklyre.dto.request.EndpointPaths;
import com.darvybm.mocklyre.engine.CorsSupport;
import com.darvybm.mocklyre.engine.EngineErrors;
import com.darvybm.mocklyre.engine.EngineResponse;
import com.darvybm.mocklyre.engine.IncomingRequest;
import com.darvybm.mocklyre.engine.Resolution.ProjectContext;
import com.darvybm.mocklyre.service.EndpointControlService;
import com.darvybm.mocklyre.webhook.WebhookJson;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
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
 * The p-endpoints' control endpoints, under {@code /m/{publicId}/_endpoints/{id}}, with the
 * endpoint's control key in {@code X-Control-Key}: tests read the calls it received ({@code GET
 * /requests}) and start its checks over ({@code POST /reset}), such as the count of the first calls
 * that fail.
 */
@Component
@Order(Ordered.LOWEST_PRECEDENCE - 20)
public class EndpointControlFilter extends OncePerRequestFilter {

  static final String CONTROL_KEY = "X-Control-Key";
  private static final int DEFAULT_SIZE = 20;
  private static final int MAX_SIZE = 100;

  private static final Pattern CONTROL =
      Pattern.compile("^" + EndpointPaths.PREFIX + "/([^/]+)(/[^/]*)?/?$");
  private static final String CONTEXT = EndpointControlFilter.class.getName() + ".context";

  private final EndpointControlService control;
  private final WebhookJson json;
  private final MockRequestAdapter adapter;
  private final CorsSupport cors;
  private final EngineErrors errors;

  public EndpointControlFilter(
      EndpointControlService control,
      WebhookJson json,
      MockRequestAdapter adapter,
      CorsSupport cors,
      EngineErrors errors) {
    this.control = control;
    this.json = json;
    this.adapter = adapter;
    this.cors = cors;
    this.errors = errors;
  }

  /** Only paths under /_endpoints of a project that exists; the rest go on as they were. */
  @Override
  protected boolean shouldNotFilter(HttpServletRequest request) {
    Optional<MockRequestAdapter.Target> target = adapter.target(request);
    if (target.isEmpty() || !EndpointPaths.reserved(target.get().path())) {
      return true;
    }
    Optional<ProjectContext> context = control.contextOf(target.get().publicId());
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
    boolean reading = "/requests".equals(action);

    if (CorsUtils.isPreFlightRequest(request)) {
      HttpHeaders headers =
          cors.preflight(context, incoming.headers(), Set.of(reading ? "GET" : "POST", "OPTIONS"));
      adapter.write(new EngineResponse(204, headers, new byte[0]), response);
      return;
    }
    UUID id = matched.matches() ? uuid(matched.group(1)) : null;
    Optional<EndpointControlService.Target> found =
        id == null ? Optional.empty() : control.target(target.publicId(), id);
    if (found.isEmpty()) {
      fail(context, target, incoming, 404, "No p-endpoint at " + target.path(), response);
      return;
    }
    if (!keyMatches(request.getHeader(CONTROL_KEY), found.get().controlKey())) {
      fail(context, target, incoming, 401, "Missing or invalid " + CONTROL_KEY, response);
      return;
    }
    if (!"/requests".equals(action) && !"/reset".equals(action)) {
      fail(context, target, incoming, 404, "No control endpoint at " + target.path(), response);
      return;
    }
    if (!(reading ? "GET" : "POST").equals(incoming.method())) {
      HttpHeaders allow = new HttpHeaders();
      allow.setAllow(Set.of(reading ? HttpMethod.GET : HttpMethod.POST));
      EngineResponse error =
          errors.error(
              405,
              reading ? "The calls received are read with GET" : "Reset takes POST",
              context.errorFormat(),
              instance(target),
              allow);
      cors.apply(context, incoming.headers(), error.headers());
      adapter.write(error, response);
      return;
    }
    HttpHeaders headers = new HttpHeaders();
    cors.apply(context, incoming.headers(), headers);
    if (reading) {
      int size = Math.clamp(number(request.getParameter("size"), DEFAULT_SIZE), 1, MAX_SIZE);
      headers.setContentType(MediaType.APPLICATION_JSON);
      byte[] body =
          json.write(control.received(found.get().endpointId(), size))
              .getBytes(StandardCharsets.UTF_8);
      adapter.write(new EngineResponse(200, headers, body), response);
      return;
    }
    control.reset(found.get().endpointId());
    adapter.write(new EngineResponse(204, headers, new byte[0]), response);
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
