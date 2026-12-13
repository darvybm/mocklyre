package com.darvybm.mocklyre.controller.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.darvybm.mocklyre.model.entity.User;
import com.darvybm.mocklyre.model.enums.UserRole;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Data and routes apart: resources that only hold data or shape their own lists, and endpoint
 * responses that take their data from a resource.
 */
class ResourceSourcesTest extends ApiTestSupport {

  private static final String TRAINERS =
      """
      {"name": "Entrenadores", "icon": null, "basePath": "/trainers", "operations": [],
       "fields": [
         {"name": "id", "type": "INTEGER", "generator": null, "args": [], "required": true,
          "unique": true, "references": null},
         {"name": "fullName", "type": "STRING", "generator": null, "args": [],
          "required": true, "unique": false, "references": null},
         {"name": "city", "type": "STRING", "generator": null, "args": [],
          "required": false, "unique": false, "references": null}
       ],
       "records": [{"id": 1, "fullName": "Ash", "city": "Pallet"},
                   {"id": 2, "fullName": "Misty", "city": "Cerulean"}]}
      """;

  private static final String POKEMON =
      """
      {"name": "Pokémon", "icon": null, "basePath": "/pokemon",
       "operations": ["LIST", "GET"],
       "listFormat": {"paginationStyle": "PAGE", "startParam": "p", "sizeParam": "per_page",
                      "envelope": "{\\"results\\": {{items}}, \\"count\\": {{total}}, \\"pages\\": {{totalPages}}}"},
       "fields": [
         {"name": "id", "type": "INTEGER", "generator": null, "args": [], "required": true,
          "unique": true, "references": null},
         {"name": "name", "type": "STRING", "generator": null, "args": [], "required": true,
          "unique": true, "references": null},
         {"name": "level", "type": "INTEGER", "generator": null, "args": [], "required": true,
          "unique": false, "references": null},
         {"name": "trainerId", "type": "INTEGER", "generator": null, "args": [],
          "required": false, "unique": false, "references": "/trainers"}
       ],
       "records": [
         {"id": 1, "name": "Pikachu", "level": 25, "trainerId": 1},
         {"id": 2, "name": "Starmie", "level": 30, "trainerId": 2},
         {"id": 3, "name": "Bulbasaur", "level": 14, "trainerId": 1}
       ]}
      """;

  private User ana;
  private String project;
  private String mock;

  @BeforeEach
  void setUp() throws Exception {
    ana = createUser("ana", UserRole.USER);
    JsonNode created =
        body(mockMvc.perform(json(post("/api/projects"), "{\"name\": \"Pokédex\"}").with(as(ana))));
    project = "/api/projects/" + created.get("id").asString();
    mock = "/m/" + created.get("publicId").asString();
    mockMvc
        .perform(json(post(project + "/resources"), TRAINERS).with(as(ana)))
        .andExpect(status().isCreated());
    mockMvc
        .perform(json(post(project + "/resources"), POKEMON).with(as(ana)))
        .andExpect(status().isCreated());
  }

  /** Creates an endpoint whose only response reads a resource; returns its id. */
  private String endpoint(String method, String path, String source, String body, int status)
      throws Exception {
    ObjectNode request = jsonMapper.createObjectNode();
    request.put("name", method + " " + path);
    request.put("method", method);
    request.put("pathTemplate", path);
    request.put("enabled", true);
    ObjectNode response = request.putArray("responses").addObject();
    response.put("name", "OK");
    response.put("defaultResponse", true);
    response.put("statusCode", status);
    response.put("contentType", "application/json");
    if (body != null) {
      response.put("body", body);
    }
    response.set("source", jsonMapper.readTree(source));
    JsonNode saved =
        body(
            mockMvc
                .perform(json(post(project + "/endpoints"), request.toString()).with(as(ana)))
                .andExpect(status().isCreated()));
    return saved.get("id").asString();
  }

  @Test
  void aResourceCanHoldDataOnly() throws Exception {
    mockMvc.perform(get(mock + "/trainers")).andExpect(status().isNotFound());
    JsonNode list = body(mockMvc.perform(get(project + "/resources").with(as(ana))));
    JsonNode trainers = list.get(1);
    assertThat(trainers.get("basePath").asString()).isEqualTo("/trainers");
    assertThat(trainers.get("operations")).isEmpty();
    assertThat(trainers.get("recordCount").asInt()).isEqualTo(2);
  }

  @Test
  void aResourceCanShapeItsOwnLists() throws Exception {
    mockMvc
        .perform(get(mock + "/pokemon?per_page=2&p=2"))
        .andExpect(status().isOk())
        .andExpect(header().string("X-Total-Count", "3"))
        .andExpect(jsonPath("$.results.length()").value(1))
        .andExpect(jsonPath("$.results[0].name").value("Bulbasaur"))
        .andExpect(jsonPath("$.count").value(3))
        .andExpect(jsonPath("$.pages").value(2));
  }

  @Test
  void listsFilteredRecordsWithTheResponsesShape() throws Exception {
    endpoint(
        "GET",
        "/trainers/{id}/pokemon",
        """
        {"resourcePath": "/pokemon", "action": "LIST",
         "filters": [{"field": "trainerId", "value": "{{request.path.id}}"}],
         "fields": ["id", "name"]}
        """,
        "{\"trainer\": {{request.path.id}}, \"pokemon\": {{items}}, \"total\": {{total}}}",
        200);

    mockMvc
        .perform(get(mock + "/trainers/1/pokemon"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.trainer").value(1))
        .andExpect(jsonPath("$.total").value(2))
        .andExpect(jsonPath("$.pokemon[0].name").value("Pikachu"))
        .andExpect(jsonPath("$.pokemon[0].level").doesNotExist());
  }

  @Test
  void withoutAShapeAListLooksLikeTheResourcesOwn() throws Exception {
    endpoint(
        "GET", "/v2/pokemon", "{\"resourcePath\": \"/pokemon\", \"action\": \"LIST\"}", null, 200);

    mockMvc
        .perform(get(mock + "/v2/pokemon?per_page=1"))
        .andExpect(jsonPath("$.results.length()").value(1))
        .andExpect(jsonPath("$.count").value(3));
  }

  @Test
  void readsOneRecordFromAnyPartOfTheRequest() throws Exception {
    endpoint(
        "GET",
        "/me",
        """
        {"resourcePath": "/trainers", "action": "GET",
         "key": "{{request.header.X-User}}", "fields": ["fullName", "city"]}
        """,
        "{\"user\": {{item}}, \"greeting\": \"Hola, {{item.fullName}}\"}",
        200);

    mockMvc
        .perform(get(mock + "/me").header("X-User", "2"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.user.fullName").value("Misty"))
        .andExpect(jsonPath("$.user.id").doesNotExist())
        .andExpect(jsonPath("$.greeting").value("Hola, Misty"));
    mockMvc
        .perform(get(mock + "/me").header("X-User", "9"))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.detail").value("No record with id 9 exists"));
    mockMvc
        .perform(get(mock + "/me"))
        .andExpect(status().isBadRequest())
        .andExpect(
            jsonPath("$.detail")
                .value("The request does not say which record: no id came with it"));
  }

  @Test
  void createsChangesAndDeletesRecords() throws Exception {
    endpoint(
        "POST",
        "/trainers/{id}/move",
        """
        {"resourcePath": "/trainers", "action": "UPDATE", "key": "{{request.path.id}}",
         "changes": "{\\"city\\": \\"{{request.body.to}}\\"}"}
        """,
        null,
        200);
    endpoint(
        "POST",
        "/signup",
        "{\"resourcePath\": \"/trainers\", \"action\": \"CREATE\"}",
        "{\"created\": {{item.id}}}",
        201);
    endpoint(
        "DELETE",
        "/trainers/{id}",
        "{\"resourcePath\": \"/trainers\", \"action\": \"DELETE\", \"key\": \"{{request.path.id}}\"}",
        null,
        204);
    endpoint(
        "GET",
        "/trainers/{id}",
        "{\"resourcePath\": \"/trainers\", \"action\": \"GET\", \"key\": \"{{request.path.id}}\"}",
        null,
        200);

    mockMvc
        .perform(json(post(mock + "/trainers/1/move"), "{\"to\": \"Viridian\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.city").value("Viridian"))
        .andExpect(jsonPath("$.fullName").value("Ash"));
    mockMvc
        .perform(json(post(mock + "/signup"), "{\"fullName\": \"Brock\"}"))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.created").value(3));
    mockMvc
        .perform(json(post(mock + "/signup"), "{\"city\": \"Pewter\"}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.detail").value("fullName is required"));
    mockMvc.perform(delete(mock + "/trainers/2")).andExpect(status().isNoContent());
    mockMvc.perform(get(mock + "/trainers/2")).andExpect(status().isNotFound());
    mockMvc.perform(get(mock + "/trainers/3")).andExpect(jsonPath("$.fullName").value("Brock"));
  }

  @Test
  void refusesSourcesTheProjectDoesNotHave() throws Exception {
    String missing =
        """
        {"name": "Bad", "method": "GET", "pathTemplate": "/bad", "enabled": true,
         "responses": [{"name": "OK", "defaultResponse": true, "statusCode": 200,
                        "contentType": "application/json",
                        "source": {"resourcePath": "/nope", "action": "LIST"}},
                       {"name": "Two", "defaultResponse": false, "statusCode": 200,
                        "contentType": "application/json",
                        "source": {"resourcePath": "/pokemon", "action": "GET",
                                   "fields": ["color"]}}]}
        """;
    mockMvc
        .perform(json(post(project + "/endpoints"), missing).with(as(ana)))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").value("responses[0].source.resourcePath"))
        .andExpect(jsonPath("$.errors[1].field").value("responses[1].source.key"))
        .andExpect(jsonPath("$.errors[2].field").value("responses[1].source.fields"));
  }

  @Test
  void endpointsFollowTheResourceAndKeepItFromGoing() throws Exception {
    endpoint("GET", "/all", "{\"resourcePath\": \"/trainers\", \"action\": \"LIST\"}", null, 200);
    JsonNode trainers = body(mockMvc.perform(get(project + "/resources").with(as(ana)))).get(1);
    String id = trainers.get("id").asString();
    assertThat(trainers.get("readBy").get(0).asString()).isEqualTo("GET /all");

    ObjectNode moved = (ObjectNode) jsonMapper.readTree(TRAINERS);
    moved.put("basePath", "/coaches");
    moved.remove("records");
    mockMvc
        .perform(json(put(project + "/resources/" + id), moved.toString()).with(as(ana)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.readBy[0]").value("GET /all"));
    mockMvc.perform(get(mock + "/all")).andExpect(jsonPath("$[1].fullName").value("Misty"));

    mockMvc
        .perform(delete(project + "/resources/" + id).with(as(ana)))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.endpoints[0]").value("GET /all"));
  }
}
