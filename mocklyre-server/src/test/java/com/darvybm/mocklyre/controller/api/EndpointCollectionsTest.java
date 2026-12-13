package com.darvybm.mocklyre.controller.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.darvybm.mocklyre.model.entity.User;
import com.darvybm.mocklyre.model.enums.UserRole;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/** Collections group p-endpoints by name, without touching their routes. */
class EndpointCollectionsTest extends ApiTestSupport {

  private User ana;
  private String project;

  @BeforeEach
  void setUp() throws Exception {
    ana = createUser("ana", UserRole.USER);
    JsonNode created =
        body(mockMvc.perform(json(post("/api/projects"), "{\"name\": \"Tienda\"}").with(as(ana))));
    project = "/api/projects/" + created.get("id").asString();
  }

  private String endpoint(String path, String collection) throws Exception {
    ObjectNode request = jsonMapper.createObjectNode();
    request.put("name", "POST " + path);
    request.put("method", "POST");
    request.put("pathTemplate", path);
    request.put("enabled", true);
    if (collection != null) {
      request.put("collection", collection);
    }
    ObjectNode response = request.putArray("responses").addObject();
    response.put("name", "OK");
    response.put("defaultResponse", true);
    response.put("statusCode", 200);
    response.put("contentType", "application/json");
    response.put("body", "{}");
    JsonNode saved =
        body(
            mockMvc
                .perform(json(post(project + "/endpoints"), request.toString()).with(as(ana)))
                .andExpect(status().isCreated()));
    return saved.get("id").asString();
  }

  @Test
  void endpointsAreGroupedByTheirCollection() throws Exception {
    String payment = endpoint("/payments", "  Pagos  ");
    endpoint("/refunds", "Pagos");
    endpoint("/login", "Autenticación");
    endpoint("/health", null);

    mockMvc
        .perform(get(project + "/endpoints/" + payment).with(as(ana)))
        .andExpect(jsonPath("$.collection").value("Pagos"));
    mockMvc
        .perform(get(project + "/endpoint-collections").with(as(ana)))
        .andExpect(jsonPath("$.length()").value(2))
        .andExpect(jsonPath("$[0].name").value("Autenticación"))
        .andExpect(jsonPath("$[0].endpointCount").value(1))
        .andExpect(jsonPath("$[1].name").value("Pagos"))
        .andExpect(jsonPath("$[1].endpointCount").value(2));
    JsonNode list = body(mockMvc.perform(get(project + "/endpoints").with(as(ana))));
    assertThat(list.get("content").findValuesAsString("collection")).contains("Pagos");
  }

  @Test
  void anEndpointMovesBetweenCollections() throws Exception {
    String health = endpoint("/health", null);
    mockMvc
        .perform(
            json(put(project + "/endpoints/" + health + "/collection"), "{\"collection\": \"Ops\"}")
                .with(as(ana)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.collection").value("Ops"))
        .andExpect(jsonPath("$.pathTemplate").value("/health"));
    mockMvc
        .perform(
            json(put(project + "/endpoints/" + health + "/collection"), "{\"collection\": \" \"}")
                .with(as(ana)))
        .andExpect(jsonPath("$.collection").doesNotExist());
  }

  @Test
  void renamingJoinsAndRemovingKeepsTheEndpoints() throws Exception {
    endpoint("/payments", "Pagos");
    endpoint("/refunds", "Reembolsos");

    mockMvc
        .perform(
            json(
                    put(project + "/endpoint-collections"),
                    "{\"name\": \"Reembolsos\", \"newName\": \"Pagos\"}")
                .with(as(ana)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.length()").value(1))
        .andExpect(jsonPath("$[0].endpointCount").value(2));
    mockMvc
        .perform(
            json(put(project + "/endpoint-collections"), "{\"name\": \"Pagos\", \"newName\": \"\"}")
                .with(as(ana)))
        .andExpect(status().isBadRequest());

    mockMvc
        .perform(delete(project + "/endpoint-collections").param("name", "Pagos").with(as(ana)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.length()").value(0));
    JsonNode list = body(mockMvc.perform(get(project + "/endpoints").with(as(ana))));
    assertThat(list.get("content")).hasSize(2);
  }

  @Test
  void theCollectionTravelsWithTheEndpoint() throws Exception {
    String payment = endpoint("/payments", "Pagos");
    mockMvc
        .perform(post(project + "/endpoints/" + payment + "/duplicate").with(as(ana)))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.collection").value("Pagos"));
    mockMvc
        .perform(get(project + "/docs").with(as(ana)))
        .andExpect(jsonPath("$.endpoints[0].collection").value("Pagos"));
  }
}
