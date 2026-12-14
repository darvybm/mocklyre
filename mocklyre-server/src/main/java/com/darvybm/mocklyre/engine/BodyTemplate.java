package com.darvybm.mocklyre.engine;

import com.darvybm.mocklyre.datagen.RecordGenerator;
import com.darvybm.mocklyre.model.enums.DataLocale;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import lombok.RequiredArgsConstructor;
import net.datafaker.Faker;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;

/**
 * Fills the variables of a templated response body, such as {@code {{request.path.id}}}, {@code
 * {{request.query.page}}}, {@code {{request.header.X-Role}}}, {@code {{request.body.user.name}}},
 * {@code {{faker.person.fullName}}}, {@code {{uuid}}} and {@code {{now}}}.
 *
 * <p>In a JSON body the result stays JSON: inside a string a value is escaped, outside one a text
 * is written as a string, a number or a JSON value as it is, and a missing value as {@code null}.
 * Variables it does not know are left as written, so a typo shows in the response.
 */
@Component
@RequiredArgsConstructor
public class BodyTemplate {

  private static final String OPEN = "{{";
  private static final String CLOSE = "}}";

  private final Clock clock;
  private final Map<DataLocale, Faker> fakers = new ConcurrentHashMap<>();

  /** The body with its variables filled from the request. */
  public String render(String body, RequestContext request, DataLocale locale, boolean json) {
    return render(body, request, locale, json, Map.of());
  }

  /**
   * The body with its variables filled from the request and from data of its own, such as {@code
   * {{items}}} or {@code {{item.name}}}: a name of the data stands for its value, and a dotted path
   * after it for a value inside.
   */
  public String render(
      String body,
      RequestContext request,
      DataLocale locale,
      boolean json,
      Map<String, @Nullable JsonNode> data) {
    if (!body.contains(OPEN)) {
      return body;
    }
    StringBuilder out = new StringBuilder(body.length() + 64);
    boolean inString = false;
    int i = 0;
    while (i < body.length()) {
      char c = body.charAt(i);
      if (c == '{' && body.startsWith(OPEN, i)) {
        int end = body.indexOf(CLOSE, i + OPEN.length());
        String name = end < 0 ? null : body.substring(i + OPEN.length(), end).strip();
        if (name != null && !name.isEmpty() && name.indexOf('\n') < 0 && name.indexOf('{') < 0) {
          Value value = resolve(name, request, locale, data);
          if (value != Value.UNKNOWN) {
            out.append(json ? asJson(value, inString) : asText(value));
            i = end + CLOSE.length();
            continue;
          }
        }
      }
      if (json) {
        if (c == '\\' && inString && i + 1 < body.length()) {
          out.append(c).append(body.charAt(i + 1));
          i += 2;
          continue;
        }
        if (c == '"') {
          inString = !inString;
        }
      }
      out.append(c);
      i++;
    }
    return out.toString();
  }

  /** What a variable stands for: a text, a JSON value, nothing, or a name it does not know. */
  private record Value(@Nullable String text, @Nullable JsonNode node) {
    static final Value UNKNOWN = new Value(null, null);
    static final Value MISSING = new Value(null, JsonNodeFactory.instance.nullNode());

    static Value of(@Nullable String text) {
      return text == null ? MISSING : new Value(text, null);
    }

    static Value of(@Nullable JsonNode node) {
      return node == null ? MISSING : new Value(null, node);
    }
  }

  private Value resolve(
      String name,
      RequestContext request,
      DataLocale locale,
      Map<String, @Nullable JsonNode> data) {
    for (Map.Entry<String, @Nullable JsonNode> entry : data.entrySet()) {
      String key = entry.getKey();
      if (name.equals(key)) {
        return Value.of(entry.getValue());
      }
      if (name.startsWith(key + ".") || name.startsWith(key + "[")) {
        return Value.of(JsonPaths.nodeAt(entry.getValue(), "$" + name.substring(key.length())));
      }
    }
    if (name.equals("uuid")) {
      return Value.of(UUID.randomUUID().toString());
    }
    if (name.equals("now")) {
      return Value.of(Instant.now(clock).truncatedTo(ChronoUnit.MILLIS).toString());
    }
    if (name.startsWith("request.path.")) {
      return Value.of(request.pathParam(name.substring("request.path.".length())));
    }
    if (name.startsWith("request.query.")) {
      return Value.of(request.queryParam(name.substring("request.query.".length())));
    }
    if (name.startsWith("request.header.")) {
      return Value.of(request.header(name.substring("request.header.".length())));
    }
    if (name.startsWith("request.body.")) {
      return Value.of(request.bodyNode("$." + name.substring("request.body.".length())));
    }
    if (name.startsWith("faker.")) {
      Faker faker = fakers.computeIfAbsent(locale, key -> new Faker(key.locale()));
      Object value;
      synchronized (faker) {
        value = RecordGenerator.fake(name.substring("faker.".length()), faker);
      }
      if (value == null) {
        return Value.UNKNOWN;
      }
      return value instanceof Number || value instanceof Boolean
          ? Value.of(node(value))
          : Value.of(value.toString());
    }
    return Value.UNKNOWN;
  }

  private static JsonNode node(Object value) {
    return switch (value) {
      case Integer number -> JsonNodeFactory.instance.numberNode(number);
      case Long number -> JsonNodeFactory.instance.numberNode(number);
      case Double number -> JsonNodeFactory.instance.numberNode(number);
      case Boolean flag -> JsonNodeFactory.instance.booleanNode(flag);
      default -> JsonNodeFactory.instance.stringNode(value.toString());
    };
  }

  private static String asText(Value value) {
    if (value.text() != null) {
      return value.text();
    }
    JsonNode node = value.node();
    if (node == null || node.isNull()) {
      return "";
    }
    return node.isValueNode() ? node.asString() : node.toString();
  }

  private static String asJson(Value value, boolean inString) {
    if (inString) {
      String quoted = JsonNodeFactory.instance.stringNode(asText(value)).toString();
      return quoted.substring(1, quoted.length() - 1);
    }
    if (value.node() != null) {
      return value.node().toString();
    }
    String text = value.text();
    return isNumber(text) ? text : JsonNodeFactory.instance.stringNode(text).toString();
  }

  private static boolean isNumber(@Nullable String text) {
    return text != null && text.matches("-?(0|[1-9][0-9]{0,17})(\\.[0-9]+)?");
  }
}
