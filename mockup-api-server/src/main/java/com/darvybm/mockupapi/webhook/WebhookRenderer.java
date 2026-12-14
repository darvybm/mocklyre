package com.darvybm.mockupapi.webhook;

import com.darvybm.mockupapi.dto.webhook.WebhookContent;
import com.darvybm.mockupapi.dto.webhook.WebhookRule;
import com.darvybm.mockupapi.dto.webhook.WebhookVariant;
import com.darvybm.mockupapi.engine.JsonPaths;
import com.darvybm.mockupapi.model.enums.MatchMode;
import com.darvybm.mockupapi.model.enums.WebhookEnvelope;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * What a webhook sends for an event: the variant its rules choose, the event's type, and the body
 * as its envelope or template makes it. The app's preview (webhook-content.ts) does the same, so
 * what the editor shows is what arrives.
 */
@Component
@RequiredArgsConstructor
public class WebhookRenderer {

  /** A {{...}} variable, as the editors mark them. */
  static final Pattern VARIABLE = Pattern.compile("\\{\\{[^{}\\n]+}}");

  /** Longest text a REGEX rule is checked against, as for the endpoints' rules. */
  static final int MAX_REGEX_INPUT = 10_000;

  private final WebhookJson json;

  /** What one event sends: the variant that chose it, its type and the body as it travels. */
  public record Rendered(@Nullable WebhookVariant variant, String type, String body) {}

  public Rendered render(WebhookContent content, WebhookEvent event) {
    return render(content, event, content.eventType());
  }

  /**
   * Renders with a type of its own for the webhook's event, such as the change a resource's record
   * went through; a variant that matches names its own.
   */
  public Rendered render(WebhookContent content, WebhookEvent event, String ownType) {
    JsonNode data = json.tree(event.data());
    WebhookVariant variant = variantFor(content, data);
    String type = variant != null && !variant.eventType().isBlank() ? variant.eventType() : ownType;
    String template =
        variant != null && variant.body() != null
            ? variant.body()
            : content.envelope() == WebhookEnvelope.CUSTOM
                ? (content.body() == null ? "" : content.body())
                : null;
    if (template == null) {
      return new Rendered(variant, type, json.pretty(json.tree(envelope(content, event, type))));
    }
    String rendered = renderTemplate(template, event, type, data);
    JsonNode parsed = json.parse(rendered);
    return new Rendered(variant, type, parsed == null ? rendered : json.pretty(parsed));
  }

  /** The variant an event sends, the first whose rules match; null for the webhook's own. */
  public @Nullable WebhookVariant variantFor(WebhookContent content, JsonNode data) {
    for (WebhookVariant variant : content.variants()) {
      if (matches(variant, data)) {
        return variant;
      }
    }
    return null;
  }

  private static boolean matches(WebhookVariant variant, JsonNode data) {
    if (variant.rules().isEmpty()) {
      return false;
    }
    return variant.matchMode() == MatchMode.ALL
        ? variant.rules().stream().allMatch(rule -> holds(rule, data))
        : variant.rules().stream().anyMatch(rule -> holds(rule, data));
  }

  /** Whether a rule holds for the data, as an endpoint's rule on the body would. */
  static boolean holds(WebhookRule rule, JsonNode data) {
    String actual = JsonPaths.valueAt(data, rule.key());
    String expected = rule.value() == null ? "" : rule.value();
    return switch (rule.operator()) {
      case EXISTS -> actual != null;
      case NOT_EXISTS -> actual == null;
      case EQUALS -> actual != null && actual.equals(expected);
      case NOT_EQUALS -> actual == null || !actual.equals(expected);
      case CONTAINS -> actual != null && actual.contains(expected);
      case REGEX -> actual != null && regexFinds(expected, actual);
    };
  }

  private static boolean regexFinds(String regex, String actual) {
    if (actual.length() > MAX_REGEX_INPUT) {
      return false;
    }
    try {
      return Pattern.compile(regex).matcher(actual).find();
    } catch (PatternSyntaxException e) {
      return false;
    }
  }

  /** The standard {id, type, created, data}, or the bare data. */
  private static Object envelope(WebhookContent content, WebhookEvent event, String type) {
    if (content.envelope() == WebhookEnvelope.NONE) {
      return event.data();
    }
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("id", event.id());
    body.put("type", type);
    body.put("created", WebhookEvent.iso(event.at()));
    body.put("data", event.data());
    return body;
  }

  /**
   * A template with its variables filled in. Inside a string a variable becomes text; alone in a
   * string ("{{data.amount}}") or outside one it keeps its JSON type, so numbers stay numbers and
   * {{data}} drops in the whole object.
   */
  String renderTemplate(String template, WebhookEvent event, String type, JsonNode data) {
    StringBuilder out = new StringBuilder(template.length() + 64);
    boolean inString = false;
    int index = 0;
    Matcher matcher = VARIABLE.matcher(template);
    while (index < template.length()) {
      char c = template.charAt(index);
      if (c == '{'
          && index + 1 < template.length()
          && template.charAt(index + 1) == '{'
          && matcher.find(index)
          && matcher.start() == index) {
        String name = template.substring(index + 2, matcher.end() - 2).strip();
        JsonNode value = variable(name, event, type, data);
        int end = matcher.end();
        boolean whole =
            inString
                && !out.isEmpty()
                && out.charAt(out.length() - 1) == '"'
                && end < template.length()
                && template.charAt(end) == '"';
        if (whole && (value == null || !value.isString())) {
          // "{{x}}" with a number, object or nothing: the value replaces the quotes too.
          out.setLength(out.length() - 1);
          out.append(json.compact(value));
          inString = false;
          index = end + 1;
          continue;
        }
        if (inString) {
          String text = value == null ? "" : value.isString() ? value.asString() : value.toString();
          String quoted = json.quote(text);
          out.append(quoted, 1, quoted.length() - 1);
        } else {
          out.append(json.compact(value));
        }
        index = end;
        continue;
      }
      if (c == '\\' && inString) {
        out.append(c);
        if (index + 1 < template.length()) {
          out.append(template.charAt(index + 1));
        }
        index += 2;
        continue;
      }
      if (c == '"') {
        inString = !inString;
      }
      out.append(c);
      index++;
    }
    return out.toString();
  }

  /** The value a variable stands for; null when there is none. */
  private @Nullable JsonNode variable(String name, WebhookEvent event, String type, JsonNode data) {
    return switch (name) {
      case "event.id" -> json.tree(event.id());
      case "event.type" -> json.tree(type);
      case "event.created" -> json.tree(WebhookEvent.iso(event.at()));
      case "event.timestamp" -> json.tree(event.at().getEpochSecond());
      case "now" -> json.tree(WebhookEvent.iso(Instant.now()));
      case "uuid" -> json.tree(UUID.randomUUID().toString());
      case "data" -> data;
      default -> {
        if (!name.startsWith("data.")) {
          yield null;
        }
        JsonNode node = data;
        for (String part : name.substring(5).split("\\.", -1)) {
          if (node == null || !node.isObject()) {
            yield null;
          }
          node = node.get(part);
        }
        yield node;
      }
    };
  }
}
