package com.darvybm.mockupapi.connector;

import static com.darvybm.mockupapi.connector.ConnectorField.API_KEY;
import static com.darvybm.mockupapi.connector.ConnectorField.API_SECRET;
import static com.darvybm.mockupapi.connector.ConnectorField.APP_ID;
import static com.darvybm.mockupapi.connector.ConnectorField.BOT_TOKEN;
import static com.darvybm.mockupapi.connector.ConnectorField.BUCKET;
import static com.darvybm.mockupapi.connector.ConnectorField.CHAT_ID;
import static com.darvybm.mockupapi.connector.ConnectorField.CLUSTER;
import static com.darvybm.mockupapi.connector.ConnectorField.DATABASE;
import static com.darvybm.mockupapi.connector.ConnectorField.DATA_REGION;
import static com.darvybm.mockupapi.connector.ConnectorField.ORGANIZATION;
import static com.darvybm.mockupapi.connector.ConnectorField.PASSWORD;
import static com.darvybm.mockupapi.connector.ConnectorField.SITE;
import static com.darvybm.mockupapi.connector.ConnectorField.TOKEN;
import static com.darvybm.mockupapi.connector.ConnectorField.URL;
import static com.darvybm.mockupapi.connector.ConnectorField.USERNAME;
import static com.darvybm.mockupapi.connector.ConnectorField.WEBHOOK_URL;

import com.darvybm.mockupapi.model.enums.DestinationCompression;
import com.darvybm.mockupapi.model.enums.DestinationFormat;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collection;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * The services reached over HTTP: generic receivers, automation webhooks, chat, observability,
 * analytics, realtime and ClickHouse. Each one gets what its own API takes; a test asks the service
 * for something that proves the address and the credentials without sending an event.
 */
@Component
public class HttpDriver implements ConnectorDriver {

  static final String USER_AGENT = "Mockeus-Connector/1.0";
  private static final int MAX_ANSWER = 300;
  private static final int MIXPANEL_PER_REQUEST = 50;

  private final Payloads payloads;
  private final Network network;
  private final HttpClient client =
      HttpClient.newBuilder()
          .connectTimeout(Duration.ofSeconds(10))
          .followRedirects(HttpClient.Redirect.NEVER)
          .build();

  public HttpDriver(Payloads payloads, Network network) {
    this.payloads = payloads;
    this.network = network;
  }

  @Override
  public ConnectorKind.Driver driver() {
    return ConnectorKind.Driver.HTTP;
  }

  /** A request about to go out. */
  private record Call(
      String method,
      String url,
      Map<String, String> headers,
      byte @Nullable [] body,
      @Nullable String contentType) {

    static Call get(String url, Map<String, String> headers) {
      return new Call("GET", url, headers, null, null);
    }

    static Call post(String url, Map<String, String> headers, String json) {
      return new Call(
          "POST", url, headers, json.getBytes(StandardCharsets.UTF_8), "application/json");
    }
  }

  /** What the service answered. */
  private record Answer(int status, String body) {

    boolean ok() {
      return status >= 200 && status < 300;
    }
  }

  // ------------------------------------------------------------------ test

  @Override
  public String test(ConnectionConfig config, Duration timeout) throws Exception {
    ConnectorKind kind = config.kind();
    Answer answer =
        switch (kind) {
          case HTTP, ZAPIER, N8N, MAKE -> {
            String url = kind == ConnectorKind.HTTP ? config.required(URL) : webhook(config);
            Answer reached = call(new Call("HEAD", url, auth(config), null, null), timeout);
            if (reached.status() == 401 || reached.status() == 403) {
              throw rejected(reached);
            }
            yield new Answer(200, "");
          }
          case SLACK -> {
            // An empty message is refused for having no text only when the address is a hook.
            Answer slack = call(Call.post(webhook(config), Map.of(), "{}"), timeout);
            if (slack.status() == 400 || slack.ok()) {
              yield new Answer(200, "");
            }
            throw new ConnectorException(
                "Slack refused the webhook URL (HTTP " + slack.status() + ")");
          }
          case DISCORD -> call(Call.get(webhook(config), Map.of()), timeout);
          case TELEGRAM ->
              call(
                  Call.get(
                      telegram(config, "getChat") + "?chat_id=" + encode(config.required(CHAT_ID)),
                      Map.of()),
                  timeout);
          case DATADOG ->
              call(
                  Call.get(
                      "https://api." + config.required(SITE) + "/api/v1/validate",
                      Map.of("DD-API-KEY", config.required(API_KEY))),
                  timeout);
          case SPLUNK -> {
            // With a good token an empty event is refused as empty (400), not as unauthorized.
            Answer splunk = call(Call.post(splunk(config), splunkHeaders(config), ""), timeout);
            if (splunk.status() == 400 || splunk.ok()) {
              yield new Answer(200, "");
            }
            yield splunk;
          }
          case NEW_RELIC ->
              call(Call.post(newRelic(config), newRelicHeaders(config), "[]"), timeout);
          case LOKI -> call(Call.get(base(config) + "/loki/api/v1/labels", basic(config)), timeout);
          case ELASTICSEARCH, OPENSEARCH ->
              call(Call.get(base(config) + "/", search(config)), timeout);
          case CLICKHOUSE ->
              call(Call.get(base(config) + "/?query=SELECT%201", clickHouse(config)), timeout);
          case TINYBIRD ->
              call(Call.get(base(config) + "/v0/datasources", bearer(config, TOKEN)), timeout);
          case INFLUXDB -> {
            Answer buckets =
                call(
                    Call.get(
                        base(config)
                            + "/api/v2/buckets?org="
                            + encode(config.required(ORGANIZATION))
                            + "&name="
                            + encode(config.required(BUCKET)),
                        influx(config)),
                    timeout);
            if (buckets.ok() && !buckets.body().contains("\"name\"")) {
              throw new ConnectorException(
                  "The bucket " + config.required(BUCKET) + " does not exist in the organization");
            }
            yield buckets;
          }
          case MIXPANEL ->
              call(Call.post("https://api.mixpanel.com/track?verbose=1", Map.of(), "[]"), timeout);
          case POSTHOG ->
              call(
                  Call.post(
                      base(config) + "/batch/",
                      Map.of(),
                      payloads.json(
                          Map.of("api_key", config.required(API_KEY), "batch", List.of()))),
                  timeout);
          case ABLY ->
              call(Call.get("https://rest.ably.io/channels?limit=1", ably(config)), timeout);
          case PUSHER -> call(pusher(config, "GET", "/channels", null), timeout);
          case SUPABASE -> call(Call.get(base(config) + "/rest/v1/", supabase(config)), timeout);
          default -> throw new IllegalArgumentException(kind + " is not reached over HTTP");
        };
    if (!answer.ok()) {
      throw answer.status() == 401 || answer.status() == 403
          ? rejected(answer)
          : new ConnectorException(
              "The service answered HTTP " + answer.status() + excerpt(answer.body()));
    }
    return "Reached " + host(config);
  }

  // ------------------------------------------------------------------ send

  @Override
  public Sink open(ConnectionConfig config, Duration timeout) {
    return new Sink() {
      @Override
      public void send(Outgoing outgoing) throws Exception {
        for (Call call : calls(config, outgoing)) {
          Answer answer = call(call, timeout);
          if (!answer.ok()) {
            throw answer.status() == 401 || answer.status() == 403
                ? rejected(answer)
                : new ConnectorException(
                    "The service answered HTTP " + answer.status() + excerpt(answer.body()));
          }
          bulkErrors(config.kind(), answer);
        }
      }

      @Override
      public void close() {
        // Nothing stays open between requests.
      }
    };
  }

  /** The requests that carry a group of events, one per event where the service takes one. */
  private List<Call> calls(ConnectionConfig config, Outgoing outgoing) throws Exception {
    String target = outgoing.target();
    List<Outgoing.Item> items = outgoing.items();
    List<Call> calls = new ArrayList<>();
    switch (config.kind()) {
      case HTTP -> {
        boolean lines = outgoing.format() == DestinationFormat.NDJSON;
        String body = lines ? ndjson(items) : array(items);
        calls.add(
            compressed(
                new Call(
                    "POST",
                    joined(config.required(URL), target),
                    auth(config),
                    body.getBytes(StandardCharsets.UTF_8),
                    lines ? "application/x-ndjson" : "application/json"),
                outgoing.compression()));
      }
      case ZAPIER, N8N, MAKE -> {
        for (Outgoing.Item item : items) {
          calls.add(
              Call.post(
                  webhook(config),
                  Map.of(),
                  "{\"event\":" + payloads.json(target) + ",\"data\":" + item.json() + "}"));
        }
      }
      case SLACK -> {
        for (Outgoing.Item item : items) {
          calls.add(
              Call.post(
                  webhook(config),
                  Map.of(),
                  payloads.json(
                      Map.of("channel", target, "text", "```" + clip(item.json(), 3500) + "```"))));
        }
      }
      case DISCORD -> {
        for (Outgoing.Item item : items) {
          calls.add(
              Call.post(
                  webhook(config),
                  Map.of(),
                  payloads.json(
                      Map.of("content", "```json\n" + clip(item.json(), 1900) + "\n```"))));
        }
      }
      case TELEGRAM -> {
        for (Outgoing.Item item : items) {
          calls.add(
              Call.post(
                  telegram(config, "sendMessage"),
                  Map.of(),
                  payloads.json(
                      Map.of(
                          "chat_id", config.required(CHAT_ID), "text", clip(item.json(), 4000)))));
        }
      }
      case DATADOG -> {
        List<Map<String, Object>> logs = new ArrayList<>();
        for (Outgoing.Item item : items) {
          logs.add(Map.of("ddsource", "mockeus", "service", target, "message", item.json()));
        }
        calls.add(
            compressed(
                Call.post(
                    "https://http-intake.logs." + config.required(SITE) + "/api/v2/logs",
                    Map.of("DD-API-KEY", config.required(API_KEY)),
                    payloads.json(logs)),
                outgoing.compression()));
      }
      case SPLUNK -> {
        StringBuilder body = new StringBuilder();
        for (Outgoing.Item item : items) {
          body.append("{\"index\":")
              .append(payloads.json(target))
              .append(",\"sourcetype\":\"_json\",\"source\":\"mockeus\",\"event\":")
              .append(item.json())
              .append("}\n");
        }
        calls.add(
            compressed(
                Call.post(splunk(config), splunkHeaders(config), body.toString()),
                outgoing.compression()));
      }
      case NEW_RELIC -> {
        List<Map<String, Object>> logs = new ArrayList<>();
        for (Outgoing.Item item : items) {
          logs.add(Map.of("message", item.json()));
        }
        calls.add(
            compressed(
                Call.post(
                    newRelic(config),
                    newRelicHeaders(config),
                    payloads.json(
                        List.of(
                            Map.of(
                                "common",
                                Map.of(
                                    "attributes", Map.of("logtype", target, "source", "mockeus")),
                                "logs",
                                logs)))),
                outgoing.compression()));
      }
      case LOKI -> {
        List<List<String>> values = new ArrayList<>();
        long nanos = nanos();
        for (Outgoing.Item item : items) {
          values.add(List.of(String.valueOf(nanos++), item.json()));
        }
        calls.add(
            compressed(
                Call.post(
                    base(config) + "/loki/api/v1/push",
                    basic(config),
                    payloads.json(
                        Map.of(
                            "streams",
                            List.of(
                                Map.of(
                                    "stream",
                                    Map.of("job", target, "source", "mockeus"),
                                    "values",
                                    values))))),
                outgoing.compression()));
      }
      case ELASTICSEARCH, OPENSEARCH -> {
        StringBuilder body = new StringBuilder();
        String action = "{\"index\":{\"_index\":" + payloads.json(target) + "}}\n";
        for (Outgoing.Item item : items) {
          body.append(action).append(item.json()).append('\n');
        }
        calls.add(
            compressed(
                new Call(
                    "POST",
                    base(config) + "/_bulk",
                    search(config),
                    body.toString().getBytes(StandardCharsets.UTF_8),
                    "application/x-ndjson"),
                outgoing.compression()));
      }
      case CLICKHOUSE -> {
        boolean csv = outgoing.format() == DestinationFormat.CSV;
        String query =
            "INSERT INTO "
                + quoted(config.required(DATABASE))
                + "."
                + quoted(target)
                + (csv ? " FORMAT CSVWithNames" : " FORMAT JSONEachRow");
        byte[] body =
            (csv ? payloads.csv(outgoing.events()) : ndjson(items))
                .getBytes(StandardCharsets.UTF_8);
        calls.add(
            compressed(
                new Call(
                    "POST",
                    base(config) + "/?query=" + encode(query),
                    clickHouse(config),
                    body,
                    csv ? "text/csv" : "application/x-ndjson"),
                outgoing.compression()));
      }
      case TINYBIRD ->
          calls.add(
              compressed(
                  new Call(
                      "POST",
                      base(config) + "/v0/events?name=" + encode(target),
                      bearer(config, TOKEN),
                      ndjson(items).getBytes(StandardCharsets.UTF_8),
                      "application/x-ndjson"),
                  outgoing.compression()));
      case INFLUXDB -> {
        String lines = InfluxLines.of(target, outgoing.events(), System.currentTimeMillis());
        if (!lines.isEmpty()) {
          calls.add(
              compressed(
                  new Call(
                      "POST",
                      base(config)
                          + "/api/v2/write?precision=ms&org="
                          + encode(config.required(ORGANIZATION))
                          + "&bucket="
                          + encode(config.required(BUCKET)),
                      influx(config),
                      lines.getBytes(StandardCharsets.UTF_8),
                      "text/plain; charset=utf-8"),
                  outgoing.compression()));
        }
      }
      case MIXPANEL -> {
        String token = config.required(TOKEN);
        for (int from = 0; from < items.size(); from += MIXPANEL_PER_REQUEST) {
          List<Map<String, Object>> events = new ArrayList<>();
          for (Outgoing.Item item :
              items.subList(from, Math.min(items.size(), from + MIXPANEL_PER_REQUEST))) {
            Map<String, Object> properties = new LinkedHashMap<>(item.event());
            properties.put("token", token);
            properties.put("time", System.currentTimeMillis());
            properties.putIfAbsent("distinct_id", distinctId(item));
            events.add(Map.of("event", target, "properties", properties));
          }
          calls.add(
              compressed(
                  Call.post("https://api.mixpanel.com/track", Map.of(), payloads.json(events)),
                  outgoing.compression()));
        }
      }
      case POSTHOG -> {
        List<Map<String, Object>> batch = new ArrayList<>();
        for (Outgoing.Item item : items) {
          batch.add(
              Map.of(
                  "event",
                  target,
                  "distinct_id",
                  distinctId(item),
                  "properties",
                  item.event(),
                  "timestamp",
                  Instant.now().toString()));
        }
        calls.add(
            compressed(
                Call.post(
                    base(config) + "/batch/",
                    Map.of(),
                    payloads.json(Map.of("api_key", config.required(API_KEY), "batch", batch))),
                outgoing.compression()));
      }
      case ABLY -> {
        StringBuilder body = new StringBuilder("[");
        for (Outgoing.Item item : items) {
          if (body.length() > 1) {
            body.append(',');
          }
          body.append("{\"name\":")
              .append(payloads.json(name(item)))
              .append(",\"data\":")
              .append(item.json())
              .append('}');
        }
        calls.add(
            Call.post(
                "https://rest.ably.io/channels/" + encode(target) + "/messages",
                ably(config),
                body.append(']').toString()));
      }
      case PUSHER -> {
        for (Outgoing.Item item : items) {
          calls.add(
              pusher(
                  config,
                  "POST",
                  "/events",
                  payloads.json(
                      Map.of("name", name(item), "channel", target, "data", item.json()))));
        }
      }
      case SUPABASE -> {
        StringBuilder messages = new StringBuilder("{\"messages\":[");
        boolean first = true;
        for (Outgoing.Item item : items) {
          if (!first) {
            messages.append(',');
          }
          first = false;
          messages
              .append("{\"topic\":")
              .append(payloads.json(target))
              .append(",\"event\":")
              .append(payloads.json(name(item)))
              .append(",\"payload\":")
              .append(item.json())
              .append('}');
        }
        calls.add(
            Call.post(
                base(config) + "/realtime/v1/api/broadcast",
                supabase(config),
                messages.append("]}").toString()));
      }
      default -> throw new IllegalArgumentException(config.kind() + " is not reached over HTTP");
    }
    return calls;
  }

  /** Bulk APIs answer 200 with failed items inside: the first one says why. */
  private static void bulkErrors(ConnectorKind kind, Answer answer) {
    if ((kind == ConnectorKind.ELASTICSEARCH || kind == ConnectorKind.OPENSEARCH)
        && answer.body().contains("\"errors\":true")) {
      int reason = answer.body().indexOf("\"reason\":\"");
      String why =
          reason < 0
              ? "some events were refused"
              : answer.body().substring(reason + 10, answer.body().indexOf('"', reason + 10));
      throw new ConnectorException("The index refused events: " + why);
    }
  }

  // ------------------------------------------------------------------ requests

  private Answer call(Call call, Duration timeout) throws Exception {
    URI uri = network.checkUrl(call.url());
    HttpRequest.Builder request =
        HttpRequest.newBuilder(uri).timeout(timeout).header("User-Agent", USER_AGENT);
    call.headers().forEach(request::header);
    if (call.contentType() != null) {
      request.header("Content-Type", call.contentType());
    }
    request.method(
        call.method(),
        call.body() == null
            ? HttpRequest.BodyPublishers.noBody()
            : HttpRequest.BodyPublishers.ofByteArray(call.body()));
    try {
      HttpResponse<String> response =
          client.send(request.build(), HttpResponse.BodyHandlers.ofString());
      return new Answer(response.statusCode(), response.body() == null ? "" : response.body());
    } catch (java.net.http.HttpTimeoutException e) {
      throw new ConnectorException(
          uri.getHost() + " did not answer within " + timeout.toMillis() + " ms", e);
    } catch (java.net.ConnectException e) {
      throw new ConnectorException("Could not reach " + uri.getHost() + ": connection refused", e);
    } catch (java.io.IOException e) {
      throw new ConnectorException(
          "Could not reach " + uri.getHost() + ": " + ConnectorException.describe(e), e);
    }
  }

  private static Call compressed(Call call, DestinationCompression compression) {
    String encoding = Payloads.encoding(compression);
    if (encoding == null || call.body() == null) {
      return call;
    }
    Map<String, String> headers = new LinkedHashMap<>(call.headers());
    headers.put("Content-Encoding", encoding);
    return new Call(
        call.method(),
        call.url(),
        headers,
        Payloads.compress(call.body(), compression),
        call.contentType());
  }

  private static ConnectorException rejected(Answer answer) {
    return new ConnectorException(
        "Authentication failed: the credentials were rejected (HTTP " + answer.status() + ")");
  }

  private static String excerpt(String body) {
    String text = body.strip().replaceAll("\\s+", " ");
    if (text.isEmpty()) {
      return "";
    }
    return ": " + (text.length() > MAX_ANSWER ? text.substring(0, MAX_ANSWER) + "..." : text);
  }

  // ------------------------------------------------------------------ per service

  private static String base(ConnectionConfig config) {
    String url = config.required(URL);
    return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
  }

  private static String joined(String url, String path) {
    if (path.isBlank()) {
      return url;
    }
    return (url.endsWith("/") ? url.substring(0, url.length() - 1) : url)
        + (path.startsWith("/") ? path : "/" + path);
  }

  private static String webhook(ConnectionConfig config) {
    return config.required(WEBHOOK_URL);
  }

  private String host(ConnectionConfig config) {
    return switch (config.kind()) {
      case SLACK -> "Slack";
      case DISCORD -> "Discord";
      case TELEGRAM -> "Telegram";
      case DATADOG -> "Datadog";
      case NEW_RELIC -> "New Relic";
      case MIXPANEL -> "Mixpanel";
      case ABLY -> "Ably";
      case PUSHER -> "Pusher";
      case ZAPIER, N8N, MAKE -> URI.create(webhook(config)).getHost();
      default -> URI.create(config.required(URL)).getHost();
    };
  }

  private static Map<String, String> auth(ConnectionConfig config) {
    String token = config.text(TOKEN);
    return token == null ? Map.of() : Map.of("Authorization", "Bearer " + token);
  }

  private static Map<String, String> bearer(ConnectionConfig config, ConnectorField field) {
    return Map.of("Authorization", "Bearer " + config.required(field));
  }

  private static Map<String, String> basic(ConnectionConfig config) {
    String user = config.text(USERNAME);
    if (user == null) {
      return Map.of();
    }
    String password = config.text(PASSWORD);
    return Map.of(
        "Authorization",
        "Basic "
            + Base64.getEncoder()
                .encodeToString(
                    (user + ":" + (password == null ? "" : password))
                        .getBytes(StandardCharsets.UTF_8)));
  }

  private static Map<String, String> search(ConnectionConfig config) {
    return config.kind() == ConnectorKind.ELASTICSEARCH
        ? Map.of("Authorization", "ApiKey " + config.required(API_KEY))
        : basic(config);
  }

  private static Map<String, String> clickHouse(ConnectionConfig config) {
    Map<String, String> headers = new LinkedHashMap<>();
    headers.put("X-ClickHouse-Database", config.required(DATABASE));
    String user = config.text(USERNAME);
    if (user != null) {
      headers.put("X-ClickHouse-User", user);
    }
    String password = config.text(PASSWORD);
    if (password != null) {
      headers.put("X-ClickHouse-Key", password);
    }
    return headers;
  }

  private static Map<String, String> influx(ConnectionConfig config) {
    return Map.of("Authorization", "Token " + config.required(TOKEN));
  }

  private static String splunk(ConnectionConfig config) {
    return base(config) + "/services/collector/event";
  }

  private static Map<String, String> splunkHeaders(ConnectionConfig config) {
    return Map.of("Authorization", "Splunk " + config.required(TOKEN));
  }

  private static String newRelic(ConnectionConfig config) {
    return "EU".equals(config.text(DATA_REGION))
        ? "https://log-api.eu.newrelic.com/log/v1"
        : "https://log-api.newrelic.com/log/v1";
  }

  private static Map<String, String> newRelicHeaders(ConnectionConfig config) {
    return Map.of("Api-Key", config.required(API_KEY));
  }

  private static String telegram(ConnectionConfig config, String method) {
    return "https://api.telegram.org/bot" + config.required(BOT_TOKEN) + "/" + method;
  }

  private static Map<String, String> ably(ConnectionConfig config) {
    return Map.of(
        "Authorization",
        "Basic "
            + Base64.getEncoder()
                .encodeToString(config.required(API_KEY).getBytes(StandardCharsets.UTF_8)));
  }

  private static Map<String, String> supabase(ConnectionConfig config) {
    String key = config.required(API_KEY);
    return Map.of("apikey", key, "Authorization", "Bearer " + key);
  }

  /** A Pusher request, signed with the app's secret as its REST API asks. */
  private static Call pusher(
      ConnectionConfig config, String method, String path, @Nullable String body) throws Exception {
    String fullPath = "/apps/" + config.required(APP_ID) + path;
    TreeMap<String, String> query = new TreeMap<>();
    query.put("auth_key", config.required(API_KEY));
    query.put("auth_timestamp", String.valueOf(Instant.now().getEpochSecond()));
    query.put("auth_version", "1.0");
    if (body != null) {
      query.put(
          "body_md5",
          HexFormat.of()
              .formatHex(
                  MessageDigest.getInstance("MD5").digest(body.getBytes(StandardCharsets.UTF_8))));
    }
    StringBuilder text = new StringBuilder();
    query.forEach((key, value) -> {
      if (!text.isEmpty()) {
        text.append('&');
      }
      text.append(key).append('=').append(value);
    });
    String secret = config.text(API_SECRET);
    if (secret == null) {
      throw new ConnectorException("Missing value for apiSecret");
    }
    Mac mac = Mac.getInstance("HmacSHA256");
    mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
    String signature =
        HexFormat.of()
            .formatHex(
                mac.doFinal(
                    (method + "\n" + fullPath + "\n" + text).getBytes(StandardCharsets.UTF_8)));
    String url =
        "https://api-"
            + config.required(CLUSTER).toLowerCase(Locale.ROOT)
            + ".pusher.com"
            + fullPath
            + "?"
            + text
            + "&auth_signature="
            + signature;
    return body == null ? Call.get(url, Map.of()) : Call.post(url, Map.of(), body);
  }

  private String array(List<Outgoing.Item> items) {
    StringBuilder body = new StringBuilder("[");
    for (Outgoing.Item item : items) {
      if (body.length() > 1) {
        body.append(',');
      }
      body.append(item.json());
    }
    return body.append(']').toString();
  }

  private static String ndjson(List<Outgoing.Item> items) {
    StringBuilder lines = new StringBuilder();
    for (Outgoing.Item item : items) {
      lines.append(item.json()).append('\n');
    }
    return lines.toString();
  }

  private static String name(Outgoing.Item item) {
    return item.type() == null ? "event" : item.type();
  }

  /** Who the analytics services file an event under: its id or source, else Mockeus. */
  private static String distinctId(Outgoing.Item item) {
    for (String key : List.of("distinct_id", "userId", "user_id", "sourceId", "source", "id")) {
      Object value = item.event().get(key);
      if (value != null && !(value instanceof Map<?, ?>) && !(value instanceof Collection<?>)) {
        return String.valueOf(value);
      }
    }
    return "mockeus";
  }

  private static String quoted(String identifier) {
    return "`" + identifier.replace("`", "``") + "`";
  }

  private static String encode(String value) {
    return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
  }

  private static String clip(String text, int max) {
    return text.length() > max ? text.substring(0, max) + "..." : text;
  }

  private static long nanos() {
    Instant now = Instant.now();
    return now.getEpochSecond() * 1_000_000_000L + now.getNano();
  }
}
