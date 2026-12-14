package com.darvybm.mockupapi.controller.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.darvybm.mockupapi.model.entity.User;
import com.darvybm.mockupapi.model.enums.UserRole;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/** The overview, the docs and their sharing, and export and import over HTTP. */
class DocsOverviewApiControllerTest extends ApiTestSupport {

  private User ana;
  private String projectId;
  private String publicId;
  private String base;

  @BeforeEach
  void setUp() throws Exception {
    ana = createUser("ana", UserRole.USER);
    JsonNode project =
        body(
            mockMvc.perform(
                json(post("/api/projects"), "{\"name\": \"Bookstore\"}").with(as(ana))));
    projectId = project.get("id").asString();
    publicId = project.get("publicId").asString();
    base = "/api/projects/" + projectId;
    mockMvc
        .perform(json(post(base + "/resources"), ResourceApiControllerTest.BOOKS).with(as(ana)))
        .andExpect(status().isCreated());
  }

  @Test
  void theOverviewCountsTheLastDayByHour() throws Exception {
    JsonNode empty = body(mockMvc.perform(get(base + "/overview").with(as(ana))));
    assertThat(empty.get("hours")).hasSize(24);
    assertThat(empty.get("ok")).hasSize(24).allSatisfy(v -> assertThat(v.asInt()).isZero());
    assertThat(empty.get("p95LatencyMs").isNull()).isTrue();
    assertThat(empty.get("hasRequests").asBoolean()).isFalse();
    assertThat(empty.get("docsShared").asBoolean()).isFalse();

    mockMvc.perform(get("/m/" + publicId + "/books")).andExpect(status().isOk());
    mockMvc.perform(get("/m/" + publicId + "/books")).andExpect(status().isOk());
    mockMvc.perform(get("/m/" + publicId + "/books/999999")).andExpect(status().isNotFound());

    JsonNode overview = body(mockMvc.perform(get(base + "/overview").with(as(ana))));
    assertThat(overview.get("ok").get(23).asInt()).isEqualTo(2);
    assertThat(overview.get("errors").get(23).asInt()).isEqualTo(1);
    assertThat(overview.get("p95LatencyMs").isNull()).isFalse();
    assertThat(overview.get("hasRequests").asBoolean()).isTrue();
    assertThat(overview.get("hours").get(23).asString()).endsWith(":00:00Z");
  }

  @Test
  void docsAreReadByAnyoneOnlyOnceShared() throws Exception {
    mockMvc
        .perform(
            json(
                    put(base + "/auth"),
                    "{\"type\": \"API_KEY\", \"apiKeyHeader\": \"X-Key\", \"apiKeyValue\":"
                        + " \"llave-secreta\"}")
                .with(as(ana)))
        .andExpect(status().isOk());

    String docs =
        mockMvc
            .perform(get(base + "/docs").with(as(ana)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.project.name").value("Bookstore"))
            .andExpect(jsonPath("$.project.auth.type").value("API_KEY"))
            .andExpect(jsonPath("$.project.auth.apiKeyHeader").value("X-Key"))
            .andExpect(jsonPath("$.shared").value(false))
            .andExpect(jsonPath("$.resources[0].basePath").value("/books"))
            .andExpect(jsonPath("$.resources[0].sample.id").exists())
            .andReturn()
            .getResponse()
            .getContentAsString();
    assertThat(docs).doesNotContain("llave-secreta");

    mockMvc.perform(get("/api/public/docs/" + publicId)).andExpect(status().isNotFound());

    mockMvc
        .perform(json(put(base + "/docs/sharing"), "{\"shared\": true}").with(as(ana)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.shared").value(true));

    mockMvc
        .perform(get("/api/public/docs/" + publicId))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.shared").value(true))
        .andExpect(jsonPath("$.project.publicId").value(publicId));
    mockMvc
        .perform(get(base + "/overview").with(as(ana)))
        .andExpect(jsonPath("$.docsShared").value(true));
  }

  @Test
  void exportsAndImportsOverHttp() throws Exception {
    JsonNode exported =
        body(
            mockMvc
                .perform(
                    json(
                            post(base + "/export"),
                            "{\"items\": null, \"records\": false, \"format\": \"YAML\"}")
                        .with(as(ana)))
                .andExpect(status().isOk()));
    assertThat(exported.get("filename").asString()).isEqualTo("bookstore.mockupapi.yaml");
    String content = exported.get("content").asString();

    String request =
        jsonMapper.writeValueAsString(
            java.util.Map.of("content", content, "preview", true, "actions", java.util.Map.of()));
    mockMvc
        .perform(json(post(base + "/import"), request).with(as(ana)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.format").value("YAML"))
        .andExpect(jsonPath("$.items[0].key").value("project:settings"))
        .andExpect(jsonPath("$.items[1].key").value("resource:/books"))
        .andExpect(jsonPath("$.items[1].kind").value("resource"))
        .andExpect(jsonPath("$.items[1].conflict").value(true))
        .andExpect(jsonPath("$.items[1].action").value("COPY"));

    mockMvc
        .perform(
            json(post(base + "/import"), "{\"content\": \"kind: table\", \"preview\": true}")
                .with(as(ana)))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").exists());

    mockMvc
        .perform(
            json(
                    post(base + "/export"),
                    "{\"items\": [{\"kind\": \"stream\", \"id\": \"%s\"}], \"records\": false,"
                            .formatted(java.util.UUID.randomUUID())
                        + " \"format\": \"JSON\"}")
                .with(as(ana)))
        .andExpect(status().isNotFound());
  }
}
