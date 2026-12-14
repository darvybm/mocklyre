package com.darvybm.mockupapi.webhook;

import com.darvybm.mockupapi.dto.webhook.WebhookChaos;
import com.darvybm.mockupapi.dto.webhook.WebhookContent;
import com.darvybm.mockupapi.dto.webhook.WebhookDeliverySettings;
import com.darvybm.mockupapi.dto.webhook.WebhookSignature;
import com.darvybm.mockupapi.dto.webhook.WebhookTrigger;
import com.darvybm.mockupapi.model.entity.MockWebhook;
import java.util.Iterator;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Reads and writes a webhook's JSON documents, and prints bodies as the app's editor does. */
@Component
@RequiredArgsConstructor
public class WebhookJson {

  private static final TypeReference<Map<String, String>> STRINGS = new TypeReference<>() {};

  private final JsonMapper mapper;

  public JsonMapper mapper() {
    return mapper;
  }

  public String write(Object value) {
    return mapper.writeValueAsString(value);
  }

  public WebhookTrigger trigger(MockWebhook webhook) {
    return mapper.readValue(webhook.getTriggerJson(), WebhookTrigger.class);
  }

  public WebhookContent content(MockWebhook webhook) {
    return mapper.readValue(webhook.getContentJson(), WebhookContent.class);
  }

  public WebhookDeliverySettings delivery(MockWebhook webhook) {
    return mapper.readValue(webhook.getDeliveryJson(), WebhookDeliverySettings.class);
  }

  public WebhookSignature signature(MockWebhook webhook) {
    return mapper.readValue(webhook.getSignatureJson(), WebhookSignature.class);
  }

  public WebhookChaos chaos(MockWebhook webhook) {
    return mapper.readValue(webhook.getChaosJson(), WebhookChaos.class);
  }

  public Map<String, String> strings(String json) {
    return mapper.readValue(json, STRINGS);
  }

  public JsonNode tree(@Nullable Object value) {
    return mapper.valueToTree(value);
  }

  /** JSON text read as a tree, or null when it is not JSON. */
  public @Nullable JsonNode parse(String text) {
    try {
      return mapper.readTree(text);
    } catch (JacksonException e) {
      return null;
    }
  }

  /** A string as a JSON literal, quotes and escapes included. */
  public String quote(String text) {
    return mapper.writeValueAsString(text);
  }

  /** A value as compact JSON; null for nothing. */
  public String compact(@Nullable JsonNode node) {
    return node == null || node.isMissingNode() ? "null" : node.toString();
  }

  /**
   * JSON indented with two spaces, as {@code JSON.stringify(value, null, 2)} prints it: what the
   * app's preview shows is what is sent.
   */
  public String pretty(JsonNode node) {
    StringBuilder out = new StringBuilder();
    pretty(node, out, "");
    return out.toString();
  }

  private void pretty(JsonNode node, StringBuilder out, String indent) {
    if (node.isObject()) {
      if (node.isEmpty()) {
        out.append("{}");
        return;
      }
      String inner = indent + "  ";
      out.append("{\n");
      Iterator<Map.Entry<String, JsonNode>> fields = node.properties().iterator();
      while (fields.hasNext()) {
        Map.Entry<String, JsonNode> field = fields.next();
        out.append(inner).append(quote(field.getKey())).append(": ");
        pretty(field.getValue(), out, inner);
        if (fields.hasNext()) {
          out.append(',');
        }
        out.append('\n');
      }
      out.append(indent).append('}');
    } else if (node.isArray()) {
      if (node.isEmpty()) {
        out.append("[]");
        return;
      }
      String inner = indent + "  ";
      out.append("[\n");
      for (int i = 0; i < node.size(); i++) {
        out.append(inner);
        pretty(node.get(i), out, inner);
        if (i < node.size() - 1) {
          out.append(',');
        }
        out.append('\n');
      }
      out.append(indent).append(']');
    } else if (node.isFloatingPointNumber()
        && Double.isFinite(node.asDouble())
        && node.asDouble() == Math.rint(node.asDouble())
        && Math.abs(node.asDouble()) < 1e15) {
      // 3.0 prints as 3, as in JavaScript.
      out.append((long) node.asDouble());
    } else {
      out.append(node.toString());
    }
  }
}
