package com.darvybm.mocklyre.controller.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.darvybm.mocklyre.dto.request.EndpointChecks.SignatureCheck;
import com.darvybm.mocklyre.engine.EndpointChecker;
import com.darvybm.mocklyre.model.entity.User;
import com.darvybm.mocklyre.model.enums.HmacAlgorithm;
import com.darvybm.mocklyre.model.enums.SignatureEncoding;
import com.darvybm.mocklyre.model.enums.UserRole;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/** What a p-endpoint checks before answering, and its control endpoints for tests. */
class EndpointChecksTest extends ApiTestSupport {

  private static final String WEBHOOK =
      """
      {"name": "Recibir pago", "method": "POST", "pathTemplate": "/hooks/payments",
       "enabled": true, "authMode": "NONE",
       "responses": [{"name": "OK", "defaultResponse": true, "statusCode": 200,
         "contentType": "application/json", "body": "{\\"received\\": true}"}],
       "checks": {
         "signature": {"header": "X-Signature", "secret": "s3cr3t", "algorithm": "SHA256",
                       "encoding": "HEX", "prefix": "sha256="},
         "failFirst": null}}
      """;

  private static final String FLAKY =
      """
      {"name": "Inestable", "method": "GET", "pathTemplate": "/flaky", "enabled": true,
       "authMode": "NONE",
       "responses": [{"name": "OK", "defaultResponse": true, "statusCode": 200,
         "contentType": "application/json", "body": "{\\"ok\\": true}"}],
       "checks": {"signature": null, "failFirst": {"times": 2, "status": 503}}}
      """;

  private User ana;
  private String project;
  private String mock;

  @BeforeEach
  void setUp() throws Exception {
    ana = createUser("ana", UserRole.USER);
    JsonNode created =
        body(mockMvc.perform(json(post("/api/projects"), "{\"name\": \"Pruebas\"}").with(as(ana))));
    project = "/api/projects/" + created.get("id").asString();
    mock = "/m/" + created.get("publicId").asString();
  }

  private JsonNode create(String endpoint) throws Exception {
    return body(
        mockMvc
            .perform(json(post(project + "/endpoints"), endpoint).with(as(ana)))
            .andExpect(status().isCreated()));
  }

  @Test
  void refusesARequestWhoseSignatureDoesNotMatchItsBody() throws Exception {
    JsonNode endpoint = create(WEBHOOK);
    assertThat(endpoint.path("checks").path("signature").path("header").asString())
        .isEqualTo("X-Signature");
    String body = "{\"amount\": 120}";
    String signature =
        "sha256="
            + EndpointChecker.sign(
                new SignatureCheck(
                    "X-Signature", "s3cr3t", HmacAlgorithm.SHA256, SignatureEncoding.HEX, null),
                body);

    mockMvc
        .perform(json(post(mock + "/hooks/payments"), body).header("X-Signature", signature))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.received").value(true));
    mockMvc
        .perform(
            json(post(mock + "/hooks/payments"), "{\"amount\": 999}")
                .header("X-Signature", signature))
        .andExpect(status().isUnauthorized());
    mockMvc
        .perform(json(post(mock + "/hooks/payments"), body))
        .andExpect(status().isUnauthorized());
  }

  @Test
  void failsTheFirstCallsUntilSavedOrResetAgain() throws Exception {
    JsonNode endpoint = create(FLAKY);
    String id = endpoint.path("id").asString();
    String key = endpoint.path("controlKey").asString();
    assertThat(key).startsWith("ck_");

    mockMvc.perform(get(mock + "/flaky")).andExpect(status().isServiceUnavailable());
    mockMvc.perform(get(mock + "/flaky")).andExpect(status().isServiceUnavailable());
    mockMvc.perform(get(mock + "/flaky")).andExpect(status().isOk());

    // A test starts the count over.
    mockMvc
        .perform(post(mock + "/_endpoints/" + id + "/reset").header("X-Control-Key", key))
        .andExpect(status().isNoContent());
    mockMvc.perform(get(mock + "/flaky")).andExpect(status().isServiceUnavailable());
    mockMvc
        .perform(post(mock + "/_endpoints/" + id + "/reset").header("X-Control-Key", "nope"))
        .andExpect(status().isUnauthorized());

    // Saving it again, too.
    ObjectNode saved = (ObjectNode) jsonMapper.readTree(FLAKY);
    saved.put("name", "Inestable 2");
    mockMvc
        .perform(json(put(project + "/endpoints/" + id), saved.toString()).with(as(ana)))
        .andExpect(status().isOk());
    mockMvc.perform(get(mock + "/flaky")).andExpect(status().isServiceUnavailable());
  }

  @Test
  void testsReadTheCallsAnEndpointReceived() throws Exception {
    JsonNode endpoint = create(FLAKY.replace("\"times\": 2", "\"times\": 1"));
    String id = endpoint.path("id").asString();
    String key = endpoint.path("controlKey").asString();
    mockMvc.perform(get(mock + "/flaky?page=2").header("X-Trace", "uno"));
    mockMvc.perform(get(mock + "/flaky?page=3").header("X-Trace", "dos"));

    mockMvc
        .perform(get(mock + "/_endpoints/" + id + "/requests").header("X-Control-Key", key))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.length()").value(2))
        .andExpect(jsonPath("$[0].query.page").value("3"))
        .andExpect(jsonPath("$[0].headers.x-trace").value("dos"))
        .andExpect(jsonPath("$[0].status").value(200))
        .andExpect(jsonPath("$[1].status").value(503));
    mockMvc
        .perform(get(mock + "/_endpoints/" + id + "/requests?size=1").header("X-Control-Key", key))
        .andExpect(jsonPath("$.length()").value(1));
    mockMvc
        .perform(get(mock + "/_endpoints/" + id + "/requests"))
        .andExpect(status().isUnauthorized());
    mockMvc
        .perform(
            json(post(project + "/endpoints"), FLAKY.replace("/flaky", "/_endpoints/x"))
                .with(as(ana)))
        .andExpect(status().isBadRequest());
  }

  @Test
  void theSignatureKeyNeverTravelsInAnExport() throws Exception {
    create(WEBHOOK);
    JsonNode exported =
        body(
            mockMvc.perform(
                json(post(project + "/export"), "{\"format\": \"JSON\", \"records\": false}")
                    .with(as(ana))));
    assertThat(exported.path("content").asString()).doesNotContain("s3cr3t");
    assertThat(exported.path("warnings").toString()).contains("SIGNATURE_REMOVED");
  }
}
