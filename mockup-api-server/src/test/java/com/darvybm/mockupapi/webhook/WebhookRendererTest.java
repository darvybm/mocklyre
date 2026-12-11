package com.darvybm.mockupapi.webhook;

import static org.assertj.core.api.Assertions.assertThat;

import com.darvybm.mockupapi.dto.webhook.WebhookContent;
import com.darvybm.mockupapi.dto.webhook.WebhookRule;
import com.darvybm.mockupapi.dto.webhook.WebhookVariant;
import com.darvybm.mockupapi.model.enums.MatchMode;
import com.darvybm.mockupapi.model.enums.RuleOperator;
import com.darvybm.mockupapi.model.enums.WebhookEnvelope;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** The same cases as the app's webhook-content.test.ts: what the editor shows is what is sent. */
class WebhookRendererTest {

  private final JsonMapper mapper = JsonMapper.builder().build();
  private final WebhookJson json = new WebhookJson(mapper);
  private final WebhookRenderer renderer = new WebhookRenderer(json);

  private final WebhookEvent event =
      new WebhookEvent(
          "evt_1",
          Instant.parse("2026-01-01T00:00:00Z"),
          Map.of("amount", 1999, "customer", Map.of("email", "ana@example.com")),
          null);

  private final WebhookVariant failed =
      new WebhookVariant(
          UUID.randomUUID(),
          "Rechazado",
          MatchMode.ALL,
          List.of(new WebhookRule(UUID.randomUUID(), "$.amount", RuleOperator.REGEX, "99$")),
          "payment.failed",
          null);

  private final WebhookContent content =
      new WebhookContent(
          "payment.succeeded", WebhookEnvelope.STANDARD, null, Map.of(), List.of(failed), Map.of());

  private JsonNode rendered(String template) {
    return mapper.readTree(
        renderer.renderTemplate(template, event, "payment.succeeded", json.tree(event.data())));
  }

  @Test
  void keepsTheJsonTypeOfAVariableAloneInAStringOrOutsideOne() {
    JsonNode out = rendered("{\"amount\": \"{{data.amount}}\", \"data\": {{data}}}");
    assertThat(out.get("amount").isNumber()).isTrue();
    assertThat(out.get("amount").asInt()).isEqualTo(1999);
    assertThat(out.get("data")).isEqualTo(json.tree(event.data()));
  }

  @Test
  void writesAVariableInsideALongerStringAsText() {
    JsonNode out = rendered("{\"text\": \"Hola {{data.customer.email}} ({{event.id}})\"}");
    assertThat(out.get("text").asString()).isEqualTo("Hola ana@example.com (evt_1)");
  }

  @Test
  void sendsNullForAMissingVariable() {
    assertThat(rendered("{\"x\": \"{{data.nope}}\"}").get("x").isNull()).isTrue();
  }

  @Test
  void picksTheFirstVariantWhoseRulesHold() {
    assertThat(renderer.variantFor(content, json.tree(event.data()))).isEqualTo(failed);
    assertThat(renderer.variantFor(content, json.tree(Map.of("amount", 1000)))).isNull();
  }

  @Test
  void sendsTheStandardEnvelopeWithTheVariantsType() {
    WebhookRenderer.Rendered out = renderer.render(content, event);
    assertThat(out.type()).isEqualTo("payment.failed");
    JsonNode body = mapper.readTree(out.body());
    assertThat(body.get("id").asString()).isEqualTo("evt_1");
    assertThat(body.get("type").asString()).isEqualTo("payment.failed");
    assertThat(body.get("created").asString()).isEqualTo("2026-01-01T00:00:00.000Z");
    assertThat(body.get("data").get("amount").asInt()).isEqualTo(1999);
    assertThat(out.body()).startsWith("{\n  \"id\": \"evt_1\",\n");
  }

  @Test
  void sendsTheDataAloneWithoutAnEnvelope() {
    WebhookContent bare =
        new WebhookContent(
            "payment.succeeded", WebhookEnvelope.NONE, null, Map.of(), List.of(), Map.of());
    JsonNode body = mapper.readTree(renderer.render(bare, event).body());
    assertThat(body.get("amount").asInt()).isEqualTo(1999);
    assertThat(body.has("id")).isFalse();
  }
}
