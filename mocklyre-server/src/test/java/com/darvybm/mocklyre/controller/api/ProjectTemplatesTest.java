package com.darvybm.mocklyre.controller.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.darvybm.mocklyre.model.entity.User;
import com.darvybm.mocklyre.model.enums.UserRole;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/** The templates that come with Mocklyre: new projects and pieces added to one. */
class ProjectTemplatesTest extends ApiTestSupport {

  private User ana;

  @BeforeEach
  void setUp() {
    ana = createUser("ana", UserRole.USER);
  }

  private JsonNode create(String id, String variables) throws Exception {
    return body(
        mockMvc
            .perform(
                json(
                        post("/api/templates/" + id + "/projects"),
                        "{\"variables\": " + variables + "}")
                    .with(as(ana)))
            .andExpect(status().isOk()));
  }

  private String mockOf(JsonNode created) throws Exception {
    JsonNode project =
        body(
            mockMvc
                .perform(get("/api/projects/" + created.get("projectId").asString()).with(as(ana)))
                .andExpect(status().isOk()));
    return "/m/" + project.get("publicId").asString();
  }

  @Test
  void everyTemplateCreatesItsProjectWithoutErrors() throws Exception {
    JsonNode templates =
        body(
            mockMvc
                .perform(get("/api/templates").param("kind", "project").with(as(ana)))
                .andExpect(status().isOk()));
    assertThat(templates.size()).isGreaterThanOrEqualTo(2);
    for (JsonNode template : templates) {
      JsonNode created = create(template.get("id").asString(), "{}");
      assertThat(created.get("projectId").isNull()).isFalse();
      int pieces =
          template.get("resources").asInt()
              + template.get("endpoints").asInt()
              + template.get("streams").asInt()
              + template.get("webhooks").asInt();
      assertThat(created.get("items").size()).isEqualTo(pieces);
      for (JsonNode item : created.get("items")) {
        assertThat(item.get("error").isNull())
            .as(template.get("id").asString() + " " + item.get("key").asString() + ": " + item)
            .isTrue();
      }
    }
  }

  @Test
  void writesTheValuesItAsksForIntoTheProject() throws Exception {
    JsonNode created =
        create("tienda-online", "{\"storeName\": \"La Esquina\", \"currency\": \"USD\"}");
    assertThat(created.get("projectName").asString()).isEqualTo("La Esquina");
    String mock = mockOf(created);

    JsonNode products = body(mockMvc.perform(get(mock + "/products")).andExpect(status().isOk()));
    assertThat(products.toString()).contains("\"currency\":\"USD\"");
    mockMvc
        .perform(json(post(mock + "/cart/coupons"), "{\"code\": \"DESCUENTO10\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.discountPercent").value(10));
    mockMvc
        .perform(json(post(mock + "/cart/coupons"), "{\"code\": \"OTRO\"}"))
        .andExpect(status().is(422));
  }

  @Test
  void theLoginTemplateLetsInOnlyItsUser() throws Exception {
    String mock = mockOf(create("autenticacion-jwt", "{\"password\": \"abc123\"}"));
    mockMvc
        .perform(
            json(
                post(mock + "/auth/login"),
                "{\"email\": \"ana@ejemplo.com\", \"password\": \"abc123\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.tokenType").value("Bearer"));
    mockMvc
        .perform(
            json(
                post(mock + "/auth/login"),
                "{\"email\": \"ana@ejemplo.com\", \"password\": \"secreto123\"}"))
        .andExpect(status().isUnauthorized());
    mockMvc.perform(get(mock + "/auth/me")).andExpect(status().isUnauthorized());
    mockMvc
        .perform(get(mock + "/auth/me").header("Authorization", "Bearer x"))
        .andExpect(status().isOk());
  }

  private int projects;

  private JsonNode newProject() throws Exception {
    projects++;
    return body(
        mockMvc
            .perform(
                json(post("/api/projects"), "{\"name\": \"Vacío " + projects + "\"}").with(as(ana)))
            .andExpect(status().isCreated()));
  }

  private JsonNode add(String projectId, String id, String variables) throws Exception {
    return body(
        mockMvc
            .perform(
                json(
                        post("/api/projects/" + projectId + "/templates/" + id),
                        "{\"variables\": " + variables + "}")
                    .with(as(ana)))
            .andExpect(status().isOk()));
  }

  @Test
  void everyTemplateAddsItsPiecesToAProjectWithoutErrors() throws Exception {
    JsonNode templates =
        body(mockMvc.perform(get("/api/templates").with(as(ana))).andExpect(status().isOk()));
    for (String gallery : new String[] {"resource", "endpoint", "webhook"}) {
      JsonNode offered =
          body(
              mockMvc
                  .perform(get("/api/templates").param("kind", gallery).with(as(ana)))
                  .andExpect(status().isOk()));
      assertThat(offered.size()).as(gallery).isGreaterThanOrEqualTo(2);
    }
    for (JsonNode template : templates) {
      String projectId = newProject().get("id").asString();
      JsonNode added = add(projectId, template.get("id").asString(), "{}");
      int pieces =
          template.get("resources").asInt()
              + template.get("endpoints").asInt()
              + template.get("streams").asInt()
              + template.get("webhooks").asInt()
              + template.get("scenarios").asInt();
      assertThat(added.get("items").size()).as(template.get("id").asString()).isEqualTo(pieces);
      for (JsonNode item : added.get("items")) {
        assertThat(item.get("error").isNull())
            .as(template.get("id").asString() + " " + item.get("key").asString() + ": " + item)
            .isTrue();
      }
    }
  }

  @Test
  void addingATemplateTwiceBringsCopies() throws Exception {
    String projectId = newProject().get("id").asString();
    add(projectId, "recurso-usuarios", "{}");
    JsonNode again = add(projectId, "recurso-usuarios", "{}");
    assertThat(again.get("items").get(0).get("finalRef").asString()).isEqualTo("/users-2");
  }

  @Test
  void thePaymentsTemplateDeclinesItsCard() throws Exception {
    JsonNode project = newProject();
    add(project.get("id").asString(), "pasarela-pagos", "{\"declinedCard\": \"4111\"}");
    String mock = "/m/" + project.get("publicId").asString();
    mockMvc
        .perform(json(post(mock + "/payments"), "{\"amount\": 50, \"card\": \"4111\"}"))
        .andExpect(status().is(402));
    mockMvc
        .perform(json(post(mock + "/payments"), "{\"amount\": 50, \"card\": \"4242\"}"))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.status").value("completado"));
  }

  @Test
  void refusesValuesItCannotTake() throws Exception {
    mockMvc
        .perform(
            json(
                    post("/api/templates/tienda-online/projects"),
                    "{\"variables\": {\"currency\": \"ARS\", \"color\": \"rojo\"}}")
                .with(as(ana)))
        .andExpect(status().isBadRequest());
    mockMvc
        .perform(
            json(
                    post("/api/templates/tienda-online/projects"),
                    "{\"variables\": {\"storeName\": \"La \\\"Esquina\\\"\"}}")
                .with(as(ana)))
        .andExpect(status().isBadRequest());
    mockMvc
        .perform(json(post("/api/templates/no-existe/projects"), "{}").with(as(ana)))
        .andExpect(status().isNotFound());
  }
}
