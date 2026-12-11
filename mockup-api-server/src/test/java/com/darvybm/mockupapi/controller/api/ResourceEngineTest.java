package com.darvybm.mockupapi.controller.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.darvybm.mockupapi.model.entity.User;
import com.darvybm.mockupapi.model.enums.UserRole;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/** The CRUD routes resources answer on a project's mock API ({@code /m/...}). */
class ResourceEngineTest extends ApiTestSupport {

  private static final String TRAINERS =
      """
      {"name": "Entrenadores", "icon": null, "basePath": "/trainers",
       "operations": ["LIST", "GET"],
       "fields": [
         {"name": "id", "type": "INTEGER", "generator": null, "args": [], "required": true,
          "unique": true, "references": null},
         {"name": "fullName", "type": "STRING", "generator": "person.fullName", "args": [],
          "required": true, "unique": false, "references": null}
       ],
       "records": [{"id": 1, "fullName": "Ash"}, {"id": 2, "fullName": "Misty"}]}
      """;

  private static final String POKEMON =
      """
      {"name": "Pokémon", "icon": null, "basePath": "/pokemon",
       "operations": ["LIST", "GET", "CREATE", "REPLACE", "UPDATE", "DELETE"],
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
         {"id": 3, "name": "Onix", "level": 14, "trainerId": null}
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
    mockMvc.perform(json(post(project + "/resources"), TRAINERS).with(as(ana)));
    mockMvc.perform(json(post(project + "/resources"), POKEMON).with(as(ana)));
  }

  private void settings(String json) throws Exception {
    mockMvc
        .perform(json(put(project + "/settings"), json).with(as(ana)))
        .andExpect(status().isOk());
  }

  @Test
  void listsWithPagingSortingFiltersAndSearch() throws Exception {
    mockMvc
        .perform(get(mock + "/pokemon?size=2&sort=level,desc"))
        .andExpect(status().isOk())
        .andExpect(header().string("X-Total-Count", "3"))
        .andExpect(jsonPath("$.length()").value(2))
        .andExpect(jsonPath("$[0].name").value("Starmie"))
        .andExpect(jsonPath("$[1].name").value("Pikachu"));
    mockMvc
        .perform(get(mock + "/pokemon?page=2&size=2"))
        .andExpect(jsonPath("$[0].name").value("Onix"));
    mockMvc
        .perform(get(mock + "/pokemon?trainerId=2"))
        .andExpect(jsonPath("$.length()").value(1))
        .andExpect(jsonPath("$[0].name").value("Starmie"));
    mockMvc.perform(get(mock + "/pokemon?q=pika")).andExpect(jsonPath("$[0].id").value(1));
    mockMvc
        .perform(get(mock + "/pokemon?sort=color"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.detail").value("Cannot sort by 'color': it is not a field"));
  }

  @Test
  void followsTheProjectsEnvelopePagingAndNaming() throws Exception {
    settings(
        """
        {"paginationStyle": "CURSOR", "responseEnvelope": "DATA_META",
         "namingConvention": "SNAKE_CASE", "errorFormat": "SIMPLE"}
        """);

    JsonNode first = body(mockMvc.perform(get(mock + "/pokemon?limit=2")));
    assertThat(first.get("data")).hasSize(2);
    assertThat(first.get("data").get(0).has("trainer_id")).isTrue();
    String cursor = first.get("meta").get("next_cursor").asString();
    mockMvc
        .perform(get(mock + "/pokemon?limit=2&cursor=" + cursor))
        .andExpect(jsonPath("$.data.length()").value(1))
        .andExpect(jsonPath("$.meta.next_cursor").value((Object) null));
    mockMvc
        .perform(get(mock + "/pokemon/99"))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.message").value("No record with id 99 exists"));
    mockMvc
        .perform(
            json(post(mock + "/pokemon"), "{\"name\": \"Eevee\", \"level\": 5, \"trainer_id\": 1}"))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.trainer_id").value(1));
  }

  @Test
  void expandsRelatedRecords() throws Exception {
    mockMvc
        .perform(get(mock + "/pokemon/1?expand=trainerId"))
        .andExpect(jsonPath("$.trainerId.fullName").value("Ash"));
    mockMvc
        .perform(get(mock + "/pokemon?expand=trainerId&sort=id"))
        .andExpect(jsonPath("$[1].trainerId.fullName").value("Misty"))
        .andExpect(jsonPath("$[2].trainerId").value((Object) null));
    mockMvc.perform(get(mock + "/pokemon?expand=level")).andExpect(status().isBadRequest());
  }

  @Test
  void createsReplacesUpdatesAndDeletesWithChecks() throws Exception {
    mockMvc
        .perform(json(post(mock + "/pokemon"), "{\"name\": \"Eevee\", \"level\": 5}"))
        .andExpect(status().isCreated())
        .andExpect(header().string("Location", "/pokemon/4"))
        .andExpect(jsonPath("$.id").value(4))
        .andExpect(jsonPath("$.trainerId").value((Object) null));
    mockMvc
        .perform(json(post(mock + "/pokemon"), "{\"name\": \"Eevee\", \"level\": 6}"))
        .andExpect(status().isConflict());
    mockMvc
        .perform(json(post(mock + "/pokemon"), "{\"level\": \"high\", \"trainerId\": 9}"))
        .andExpect(status().isBadRequest())
        .andExpect(
            jsonPath("$.detail")
                .value(
                    "name is required; level must be a whole number; trainerId: no /trainers"
                        + " record has the id 9"));

    mockMvc
        .perform(json(put(mock + "/pokemon/4"), "{\"name\": \"Vaporeon\", \"level\": 20}"))
        .andExpect(jsonPath("$.id").value(4))
        .andExpect(jsonPath("$.name").value("Vaporeon"));
    mockMvc
        .perform(json(patch(mock + "/pokemon/4"), "{\"level\": 21}"))
        .andExpect(jsonPath("$.name").value("Vaporeon"))
        .andExpect(jsonPath("$.level").value(21));
    mockMvc.perform(delete(mock + "/pokemon/4")).andExpect(status().isNoContent());
    mockMvc.perform(get(mock + "/pokemon/4")).andExpect(status().isNotFound());
  }

  @Test
  void answersOnlyTheOperationsTheResourceHas() throws Exception {
    mockMvc
        .perform(json(post(mock + "/trainers"), "{\"fullName\": \"Brock\"}"))
        .andExpect(status().isMethodNotAllowed())
        .andExpect(header().string("Allow", "GET"));
  }

  @Test
  void aHandDefinedEndpointWinsOverTheResource() throws Exception {
    mockMvc.perform(
        json(
                post(project + "/endpoints"),
                """
                {"name": "Fixed list", "method": "GET", "pathTemplate": "/pokemon", "enabled": true,
                 "responses": [{"name": "OK", "defaultResponse": true, "statusCode": 200,
                                "contentType": "application/json", "body": "[]"}]}
                """)
            .with(as(ana)));

    mockMvc.perform(get(mock + "/pokemon")).andExpect(jsonPath("$.length()").value(0));
    mockMvc.perform(get(mock + "/pokemon/1")).andExpect(jsonPath("$.name").value("Pikachu"));
  }

  @Test
  void theInspectorNamesTheResourceThatAnswered() throws Exception {
    mockMvc.perform(get(mock + "/pokemon"));

    mockMvc
        .perform(get(project + "/requests").with(as(ana)))
        .andExpect(jsonPath("$[0].endpointName").value("Pokémon"));
    mockMvc
        .perform(get(project + "/requests?unmatched=true").with(as(ana)))
        .andExpect(jsonPath("$.length()").value(0));
  }

  @Test
  void failsOnPurposeWithoutTouchingTheRecords() throws Exception {
    String flaky =
        TRAINERS
            .replace("/trainers", "/flaky")
            .replace(
                "\"operations\": [\"LIST\", \"GET\"]", "\"operations\": [\"LIST\", \"CREATE\"]")
            .replace(
                "\"records\":",
                "\"failureRate\": 100, \"failureStatusCode\": 502, \"delayMinMs\": 0,"
                    + " \"delayMaxMs\": 0, \"records\":");
    JsonNode created =
        body(
            mockMvc
                .perform(json(post(project + "/resources"), flaky).with(as(ana)))
                .andExpect(status().isCreated()));
    assertThat(created.get("failureRate").asInt()).isEqualTo(100);
    assertThat(created.get("failureStatusCode").asInt()).isEqualTo(502);

    mockMvc
        .perform(json(post(mock + "/flaky"), "{\"fullName\": \"Brock\"}"))
        .andExpect(status().isBadGateway())
        .andExpect(jsonPath("$.detail").value("Simulated failure"));
    mockMvc.perform(get(mock + "/flaky")).andExpect(status().isBadGateway());
    mockMvc
        .perform(get(project + "/resources/" + created.get("id").asString()).with(as(ana)))
        .andExpect(jsonPath("$.recordCount").value(2));
  }

  @Test
  void rejectsAHalfOrBackwardLatencyRange() throws Exception {
    for (String range :
        new String[] {"\"delayMinMs\": 100,", "\"delayMinMs\": 500, \"delayMaxMs\": 100,"}) {
      mockMvc
          .perform(
              json(
                      post(project + "/resources"),
                      TRAINERS
                          .replace("/trainers", "/slow")
                          .replace("\"records\":", range + " \"records\":"))
                  .with(as(ana)))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.errors[0].field").value("delayMaxMs"));
    }
  }
}
