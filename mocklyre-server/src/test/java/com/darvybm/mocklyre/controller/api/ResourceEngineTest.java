package com.darvybm.mocklyre.controller.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.darvybm.mocklyre.model.entity.User;
import com.darvybm.mocklyre.model.enums.UserRole;
import java.net.URI;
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
  void filtersAndSortsValuesOfEveryKind() throws Exception {
    mockMvc
        .perform(
            json(
                    post(project + "/resources"),
                    """
                    {"name": "Cosas", "icon": null, "basePath": "/things", "operations": ["LIST"],
                     "fields": [
                       {"name": "id", "type": "INTEGER", "generator": null, "args": [],
                        "required": true, "unique": true, "references": null},
                       {"name": "text", "type": "STRING", "generator": null, "args": [],
                        "required": false, "unique": false, "references": null},
                       {"name": "price", "type": "NUMBER", "generator": null, "args": [],
                        "required": false, "unique": false, "references": null},
                       {"name": "tags", "type": "ARRAY", "generator": null, "args": [],
                        "required": false, "unique": false, "references": null}
                     ],
                     "records": [
                       {"tags": ["b", "a"], "price": 10.50, "text": "Uno\\u0000", "id": 1},
                       {"tags": [], "price": 9, "text": "barra \\\\u0000", "id": 2},
                       {"id": 3, "text": "dos"}
                     ]}
                    """)
                .with(as(ana)))
        .andExpect(status().isCreated());
    String things = mock + "/things";

    // A null character in one record breaks neither the others nor the list.
    mockMvc.perform(get(things + "?text=uno")).andExpect(jsonPath("$[0].id").value(1));
    mockMvc.perform(get(things + "?text=DOS")).andExpect(jsonPath("$[0].id").value(3));
    mockMvc
        .perform(get(things).queryParam("text", "barra \\u0000"))
        .andExpect(jsonPath("$[0].id").value(2));
    mockMvc
        .perform(get(URI.create(things + "?text=uno%00")))
        .andExpect(jsonPath("$[0].id").value(1));
    mockMvc
        .perform(get(things).queryParam("tags", "[\"\\u0000\"]"))
        .andExpect(jsonPath("$").isEmpty());
    // Numbers and lists by their value, empty for those without a value.
    mockMvc.perform(get(things + "?price=10.5")).andExpect(jsonPath("$[0].id").value(1));
    mockMvc
        .perform(get(things).queryParam("tags", "[\"b\",\"a\"]"))
        .andExpect(jsonPath("$[0].id").value(1));
    mockMvc.perform(get(things + "?price=1.05e1")).andExpect(jsonPath("$[0].id").value(1));
    mockMvc.perform(get(things + "?price=1e999999999")).andExpect(jsonPath("$").isEmpty());
    mockMvc.perform(get(things + "?id=1e999999999")).andExpect(jsonPath("$").isEmpty());
    mockMvc.perform(get(things + "?price=9&price=10.5")).andExpect(jsonPath("$.length()").value(2));
    mockMvc.perform(get(things + "?price=")).andExpect(jsonPath("$[0].id").value(3));
    mockMvc
        .perform(get(things + "?sort=price"))
        .andExpect(jsonPath("$[0].id").value(2))
        .andExpect(jsonPath("$[1].id").value(1))
        .andExpect(jsonPath("$[2].id").value(3));
    // And the record keeps its fields in the order they were written.
    String list = mockMvc.perform(get(things)).andReturn().getResponse().getContentAsString();
    assertThat(list).startsWith("[{\"tags\":[\"b\",\"a\"],\"price\":10.5");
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
    // As json-server writes it, too.
    mockMvc
        .perform(get(mock + "/pokemon?_expand=trainerId&sort=id"))
        .andExpect(jsonPath("$[0].trainerId.fullName").value("Ash"));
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

  @Test
  void keepsAndServesThousandsOfRecordsFromTheDatabase() throws Exception {
    JsonNode cities =
        body(
            mockMvc.perform(
                json(
                        post(project + "/resources"),
                        """
                        {"name": "Ciudades", "icon": null, "basePath": "/cities",
                         "operations": ["LIST", "GET", "CREATE"],
                         "fields": [
                           {"name": "id", "type": "INTEGER", "generator": null, "args": [],
                            "required": true, "unique": true, "references": null},
                           {"name": "name", "type": "STRING", "generator": "location.city",
                            "args": [], "required": true, "unique": false, "references": null},
                           {"name": "trainerId", "type": "INTEGER", "generator": null,
                            "args": [], "required": true, "unique": false,
                            "references": "/trainers"}
                         ]}
                        """)
                    .with(as(ana))));
    String records = project + "/resources/" + cities.get("id").asString() + "/records";
    mockMvc
        .perform(json(post(records + "/regenerate"), "{\"count\": 3000}").with(as(ana)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.recordCount").value(3000))
        .andExpect(jsonPath("$.recordLimit").value(100000));

    // Paging, sorting and filtering run in the database over every record.
    mockMvc
        .perform(get(mock + "/cities?size=5&page=600"))
        .andExpect(header().string("X-Total-Count", "3000"))
        .andExpect(jsonPath("$.length()").value(5))
        .andExpect(jsonPath("$[4].id").value(3000));
    mockMvc
        .perform(get(mock + "/cities?sort=id,desc&size=1"))
        .andExpect(jsonPath("$[0].id").value(3000));
    mockMvc
        .perform(get(mock + "/cities?id=1234"))
        .andExpect(header().string("X-Total-Count", "1"))
        .andExpect(jsonPath("$[0].id").value(1234));
    mockMvc
        .perform(get(mock + "/cities?trainerId=1&trainerId=2&size=1"))
        .andExpect(header().string("X-Total-Count", "3000"));
    mockMvc
        .perform(get(mock + "/cities?size=3&expand=trainerId"))
        .andExpect(jsonPath("$[0].trainerId.fullName").isString());

    // Text without accents finds it with them, and the id comes next to the last one.
    mockMvc
        .perform(
            json(post(mock + "/cities"), "{\"name\": \"Bogotá\", \"trainerId\": 1}").with(as(ana)))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.id").value(3001));
    mockMvc
        .perform(get(mock + "/cities?q=BOGOTA"))
        .andExpect(jsonPath("$[?(@.name == 'Bogotá')]").exists());
    mockMvc
        .perform(get(records + "?q=3001").with(as(ana)))
        .andExpect(jsonPath("$.content[0].id").value(3001));

    // The export is written as it is read.
    JsonNode exported = body(mockMvc.perform(get(records + "/export").with(as(ana))));
    assertThat(exported).hasSize(3001);
    assertThat(exported.get(0).get("id").asInt()).isEqualTo(1);

    // A snapshot keeps them all, compares and restores them.
    JsonNode snapshot =
        body(
            mockMvc.perform(
                json(post(project + "/snapshots"), "{\"name\": \"Antes\"}").with(as(ana))));
    assertThat(snapshot.get("recordCount").asInt()).isEqualTo(3001 + 2 + 3);
    String snapshotPath = project + "/snapshots/" + snapshot.get("id").asString();
    mockMvc.perform(json(post(records + "/regenerate"), "{\"count\": 10}").with(as(ana)));
    JsonNode compare = body(mockMvc.perform(get(snapshotPath + "/compare").with(as(ana))));
    JsonNode citiesDiff = null;
    for (JsonNode diff : compare.get("resources")) {
      if (diff.get("basePath").asString().equals("/cities")) {
        citiesDiff = diff;
      }
    }
    assertThat(citiesDiff).isNotNull();
    assertThat(citiesDiff.get("removed").asInt()).isEqualTo(2991);
    assertThat(citiesDiff.get("snapshotCount").asInt()).isEqualTo(3001);
    mockMvc.perform(post(snapshotPath + "/restore").with(as(ana))).andExpect(status().isOk());
    mockMvc
        .perform(get(mock + "/cities?size=1"))
        .andExpect(header().string("X-Total-Count", "3001"));
    JsonNode file = body(mockMvc.perform(get(snapshotPath + "/export").with(as(ana))));
    assertThat(file.get("format").asString()).isEqualTo("mocklyre.snapshot");
    assertThat(file.get("resources").get(0).get("records")).hasSize(3001);
  }
}
