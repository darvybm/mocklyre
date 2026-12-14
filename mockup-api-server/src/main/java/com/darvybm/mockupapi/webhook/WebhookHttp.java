package com.darvybm.mockupapi.webhook;

import com.darvybm.mockupapi.config.WebhookProperties;
import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.io.InputStream;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * Sends a delivery and reads the app's answer. Redirects are not followed, the whole exchange (the
 * answer's headers and body) has the webhook's time to answer, and at most 64 KB of the body are
 * kept. With private targets off, addresses of the server's own network are refused.
 */
@Slf4j
@Component
public class WebhookHttp {

  /** Most of an answer's body that is kept. */
  static final int MAX_ANSWER_BYTES = 64 * 1024;

  /** Headers the HTTP client sets itself; one asked for by the webhook is left out. */
  private static final Set<String> RESTRICTED =
      Set.of("connection", "content-length", "expect", "host", "upgrade", "te", "trailer");

  private final ExecutorService readers = Executors.newVirtualThreadPerTaskExecutor();
  private final HttpClient client =
      HttpClient.newBuilder()
          .followRedirects(HttpClient.Redirect.NEVER)
          .version(HttpClient.Version.HTTP_1_1)
          .connectTimeout(Duration.ofSeconds(10))
          .executor(readers)
          .build();
  private final boolean allowPrivate;

  public WebhookHttp(WebhookProperties properties) {
    this.allowPrivate = properties.allowPrivateTargets();
  }

  /**
   * What the app answered: its status and the first value of each header and body; a null status
   * when it did not answer in time or could not be reached.
   */
  public record Answer(
      @Nullable Integer status,
      int durationMs,
      Map<String, String> headers,
      @Nullable String body) {

    public boolean ok() {
      return status != null && status >= 200 && status < 300;
    }
  }

  public Answer send(
      String method, String url, Map<String, String> headers, String body, int timeoutMs) {
    long start = System.nanoTime();
    URI uri;
    try {
      uri = URI.create(url);
    } catch (IllegalArgumentException e) {
      return unanswered(start);
    }
    if (!reachable(uri)) {
      return unanswered(start);
    }
    HttpRequest.Builder request =
        HttpRequest.newBuilder(uri)
            .timeout(Duration.ofMillis(timeoutMs))
            .method(method, HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
    headers.forEach((name, value) -> {
      if (!RESTRICTED.contains(name.toLowerCase(Locale.ROOT))) {
        try {
          request.header(name, value);
        } catch (IllegalArgumentException e) {
          // A header the client refuses (a bad name or value) is left out.
        }
      }
    });
    CompletableFuture<HttpResponse<InputStream>> sent =
        client.sendAsync(request.build(), HttpResponse.BodyHandlers.ofInputStream());
    HttpResponse<InputStream> response;
    try {
      response = sent.get(timeoutMs, TimeUnit.MILLISECONDS);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      sent.cancel(true);
      return unanswered(start);
    } catch (ExecutionException | TimeoutException e) {
      sent.cancel(true);
      return unanswered(start);
    }
    Map<String, String> answerHeaders = new LinkedHashMap<>();
    response
        .headers()
        .map()
        .forEach((name, values) -> {
          if (!values.isEmpty() && !name.startsWith(":")) {
            answerHeaders.put(name, values.getFirst());
          }
        });
    long left = timeoutMs - elapsed(start);
    String answerBody = read(response.body(), Math.max(left, 1));
    return new Answer(response.statusCode(), (int) elapsed(start), answerHeaders, answerBody);
  }

  /** Reads up to the cap of the body, in the time left; what arrived by then is kept. */
  private String read(InputStream in, long millis) {
    CompletableFuture<byte[]> reading =
        CompletableFuture.supplyAsync(
            () -> {
              try (in) {
                return in.readNBytes(MAX_ANSWER_BYTES);
              } catch (IOException e) {
                return new byte[0];
              }
            },
            readers);
    try {
      return new String(reading.get(millis, TimeUnit.MILLISECONDS), StandardCharsets.UTF_8);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    } catch (ExecutionException | TimeoutException e) {
      // Too slow: the status counts, the body is left.
    }
    try {
      in.close();
    } catch (IOException e) {
      // Nothing more to do with it.
    }
    return "";
  }

  /** Whether deliveries may go to this address: http or https, and private ones when allowed. */
  public boolean reachable(URI uri) {
    String scheme = uri.getScheme();
    if (scheme == null
        || !(scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"))
        || uri.getHost() == null) {
      return false;
    }
    if (allowPrivate) {
      return true;
    }
    try {
      for (InetAddress address : InetAddress.getAllByName(uri.getHost())) {
        if (isPrivate(address)) {
          return false;
        }
      }
      return true;
    } catch (UnknownHostException e) {
      return false;
    }
  }

  public boolean allowsPrivate() {
    return allowPrivate;
  }

  public static boolean isPrivate(InetAddress address) {
    if (address.isAnyLocalAddress()
        || address.isLoopbackAddress()
        || address.isLinkLocalAddress()
        || address.isSiteLocalAddress()
        || address.isMulticastAddress()) {
      return true;
    }
    byte[] bytes = address.getAddress();
    if (address instanceof Inet6Address) {
      // Unique local addresses, fc00::/7.
      return (bytes[0] & 0xfe) == 0xfc;
    }
    // Shared address space (100.64.0.0/10), used inside carrier and cloud networks.
    return (bytes[0] & 0xff) == 100 && (bytes[1] & 0xc0) == 64;
  }

  private static Answer unanswered(long start) {
    return new Answer(null, (int) elapsed(start), Map.of(), null);
  }

  private static long elapsed(long start) {
    return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
  }

  @PreDestroy
  void close() {
    client.close();
    readers.shutdownNow();
  }
}
