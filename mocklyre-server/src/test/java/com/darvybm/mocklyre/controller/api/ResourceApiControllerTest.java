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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

class ResourceApiControllerTest extends ApiTestSupport {

  static final String BOOKS =
      """
      {"name": "Libros", "icon": null, "basePath": "/books",
       "operations": ["LIST", "GET", "CREATE", "REPLACE", "UPDATE", "DELETE"],
       "fields": [
         {"name": "id", "type": "INTEGER", "generator": null, "args": [], "required": true,
          "unique": true, "references": null},
         {"name": "title", "type": "STRING", "generator": "book.title", "args": [],
          "required": true, "unique": false, "references": null},
         {"name": "price", "type": "NUMBER", "generator": "commerce.price", "args": [5, 60, 2],
          "required": true, "unique": false, "references": null},
         {"name": "status", "type": "STRING", "generator": "oneOf",
          "args": ["available", "sold"], "weights": [3, 1], "required": true, "unique": false,
          "references": null},
         {"name": "tags", "type": "ARRAY", "generator": null, "args": [1, 2], "required": true,
          "unique": false, "references": null,
          "items": {"name": "", "type": "STRING", "generator": "word.noun", "args": [],
                    "required": true, "unique": false, "references": null}}
       ]}
      """;

  private User ana;
  private String resources;

  @BeforeEach
  void setUp() throws Exception {
    ana = createUser("ana", UserRole.USER);
    String projectId =
        body(mockMvc.perform(
                json(post("/api/projects"), "{\"name\": \"Bookstore\"}").with(as(ana))))
            .get("id")
            .asString();
    resources = "/api/projects/" + projectId + "/resources";
  }

  private String createBooks() throws Exception {
    return body(mockMvc.perform(json(post(resources), BOOKS).with(as(ana)))).get("id").asString();
  }

  @Test
  void createsAResourceWithGeneratedRecords() throws Exception {
    JsonNode created =
        body(
            mockMvc
                .perform(json(post(resources), BOOKS).with(as(ana)))
                .andExpect(status().isCreated()));

    assertThat(created.get("recordCount").asInt()).isEqualTo(20);
    assertThat(created.get("idField").asString()).isEqualTo("id");
    assertThat(created.get("defaultPageSize").asInt()).isEqualTo(20);
    String records = resources + "/" + created.get("id").asString() + "/records";
    JsonNode page = body(mockMvc.perform(get(records + "?size=5").with(as(ana))));
    assertThat(page.get("totalElements").asInt()).isEqualTo(20);
    assertThat(page.get("content")).hasSize(5);
    JsonNode first = page.get("content").get(0);
    assertThat(first.get("id").asInt()).isEqualTo(1);
    assertThat(first.get("price").asDouble()).isBetween(5.0, 60.0);
    assertThat(first.get("status").asString()).isIn("available", "sold");
    assertThat(first.get("tags").size()).isBetween(1, 2);
    mockMvc
        .perform(get(resources).with(as(ana)))
        .andExpect(jsonPath("$[0].basePath").value("/books"))
        .andExpect(jsonPath("$[0].fieldCount").value(5))
        .andExpect(jsonPath("$[0].recordCount").value(20));
  }

  @Test
  void rejectsBadFieldsAndTakenPaths() throws Exception {
    createBooks();

    mockMvc.perform(json(post(resources), BOOKS).with(as(ana))).andExpect(status().isConflict());
    mockMvc
        .perform(
            json(post(resources), BOOKS.replace("/books", "/other").replace("word.noun", "nope"))
                .with(as(ana)))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").value("fields[4].items.generator"));
    mockMvc
        .perform(json(post(resources), BOOKS.replace("/books", "/bad path")).with(as(ana)))
        .andExpect(status().isBadRequest());
    mockMvc
        .perform(
            json(post(resources), BOOKS.replace("/books", "/other").replace("\"title\"", "\"1st\""))
                .with(as(ana)))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").value("fields[1].name"));
  }

  @Test
  void editingKeepsTheValuesOfUnchangedFields() throws Exception {
    String id = createBooks();
    String records = resources + "/" + id + "/records";
    JsonNode before = body(mockMvc.perform(get(records + "/3").with(as(ana))));

    String renamedPrice =
        BOOKS.replace("\"price\", \"type\": \"NUMBER\"", "\"cost\", \"type\": \"NUMBER\"");
    mockMvc
        .perform(json(put(resources + "/" + id), renamedPrice).with(as(ana)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.recordCount").value(20));

    JsonNode after = body(mockMvc.perform(get(records + "/3").with(as(ana))));
    assertThat(after.get("title")).isEqualTo(before.get("title"));
    assertThat(after.has("price")).isFalse();
    assertThat(after.get("cost").asDouble()).isBetween(5.0, 60.0);
  }

  private static final String MANUAL_PRICE =
      BOOKS.replace(
          "\"generator\": \"commerce.price\", \"args\": [5, 60, 2]",
          "\"generator\": \"manual\", \"args\": []");

  @Test
  void aManualFieldIsNeverMadeUpAndKeepsWhatItHad() throws Exception {
    String id = createBooks();
    String records = resources + "/" + id + "/records";
    JsonNode before = body(mockMvc.perform(get(records + "/1").with(as(ana))));
    mockMvc
        .perform(json(put(resources + "/" + id), MANUAL_PRICE).with(as(ana)))
        .andExpect(status().isOk());
    assertThat(body(mockMvc.perform(get(records + "/1").with(as(ana))))).isEqualTo(before);

    // A new record leaves it for the person to fill in.
    JsonNode draft = body(mockMvc.perform(post(records + "/draft").with(as(ana))));
    assertThat(draft.get("price").isNull()).isTrue();
    assertThat(draft.get("title").isNull()).isFalse();

    // Renaming the field, or asking for it to be optional, does not lose the values typed.
    String renamed =
        MANUAL_PRICE
            .replace("\"name\": \"price\"", "\"name\": \"cost\"")
            .replace(
                "\"args\": [],\n    \"required\": true", "\"args\": [],\n    \"required\": false");
    mockMvc
        .perform(json(put(resources + "/" + id), renamed).with(as(ana)))
        .andExpect(status().isOk());
    assertThat(body(mockMvc.perform(get(records + "/1").with(as(ana)))).get("cost"))
        .isEqualTo(before.get("price"));
  }

  @Test
  void aResourceFilledInByHandStartsEmpty() throws Exception {
    String notes =
        """
        {"name": "Notas", "icon": null, "basePath": "/notes", "operations": [],
         "fields": [
           {"name": "id", "type": "INTEGER", "generator": null, "args": [], "required": true,
            "unique": true, "references": null},
           {"name": "text", "type": "STRING", "generator": "manual", "args": [],
            "required": true, "unique": true, "references": null}
         ]}
        """;
    mockMvc
        .perform(json(post(resources), notes).with(as(ana)))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.recordCount").value(0));
    mockMvc
        .perform(
            json(
                    post(resources),
                    notes
                        .replace("/notes", "/other")
                        .replace("\"generator\": null", "\"generator\": \"manual\""))
                .with(as(ana)))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").value("idField"));
  }

  @Test
  void editsRecordsOneByOne() throws Exception {
    String records = resources + "/" + createBooks() + "/records";

    JsonNode created =
        body(
            mockMvc
                .perform(json(post(records), "{\"title\": \"Dune\"}").with(as(ana)))
                .andExpect(status().isCreated()));
    assertThat(created.get("id").asInt()).isEqualTo(21);
    assertThat(created.get("title").asString()).isEqualTo("Dune");
    assertThat(created.get("price").isNumber()).isTrue();
    mockMvc
        .perform(get(records).with(as(ana)))
        .andExpect(jsonPath("$.content[0].title").value("Dune"));
    mockMvc
        .perform(get(records + "?q=dune").with(as(ana)))
        .andExpect(jsonPath("$.totalElements").value(1));

    mockMvc
        .perform(json(put(records + "/21"), "{\"title\": \"Dune Messiah\"}").with(as(ana)))
        .andExpect(jsonPath("$.id").value(21))
        .andExpect(jsonPath("$.title").value("Dune Messiah"));
    mockMvc
        .perform(json(post(records), "{\"id\": 21}").with(as(ana)))
        .andExpect(status().isConflict());
    mockMvc.perform(delete(records + "/21").with(as(ana))).andExpect(status().isNoContent());
    mockMvc.perform(get(records + "/21").with(as(ana))).andExpect(status().isNotFound());
  }

  @Test
  void bulkChangesTakeAnAutomaticSnapshotFirst() throws Exception {
    String id = createBooks();
    String records = resources + "/" + id + "/records";
    String snapshots = resources.replace("/resources", "/snapshots");

    String snapshotId =
        mockMvc
            .perform(json(post(records + "/regenerate"), "{\"count\": 5}").with(as(ana)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.recordCount").value(5))
            .andExpect(header().exists(RecordApiController.SNAPSHOT_HEADER))
            .andReturn()
            .getResponse()
            .getHeader(RecordApiController.SNAPSHOT_HEADER);
    mockMvc
        .perform(get(snapshots).with(as(ana)))
        .andExpect(jsonPath("$[0].id").value(snapshotId))
        .andExpect(jsonPath("$[0].kind").value("AUTO"))
        .andExpect(jsonPath("$[0].action").value("REGENERATE"))
        .andExpect(jsonPath("$[0].recordCount").value(20));

    mockMvc
        .perform(json(post(records + "/bulk-delete"), "{\"ids\": [1, \"2\"]}").with(as(ana)))
        .andExpect(status().isNoContent())
        .andExpect(header().exists(RecordApiController.SNAPSHOT_HEADER));
    mockMvc.perform(get(records).with(as(ana))).andExpect(jsonPath("$.totalElements").value(3));

    mockMvc
        .perform(
            json(put(records), "[{\"id\": 1, \"title\": \"A\"}, {\"id\": 1, \"title\": \"B\"}]")
                .with(as(ana)))
        .andExpect(status().isUnprocessableContent());
    mockMvc
        .perform(json(put(records), "[{\"id\": 7, \"title\": \"Only\"}]").with(as(ana)))
        .andExpect(jsonPath("$.recordCount").value(1));
    mockMvc
        .perform(get(records + "/export").with(as(ana)))
        .andExpect(jsonPath("$[0].title").value("Only"));
  }

  @Test
  void automaticSnapshotsFollowTheProjectSettings() throws Exception {
    String id = createBooks();
    String project = resources.replace("/resources", "");
    mockMvc.perform(
        json(
                put(project + "/settings"),
                """
                {"paginationStyle": "PAGE", "responseEnvelope": "NONE",
                 "namingConvention": "CAMEL_CASE", "errorFormat": "PROBLEM_DETAILS",
                 "autoSnapshots": false}
                """)
            .with(as(ana)));

    mockMvc
        .perform(
            json(post(resources + "/" + id + "/records/regenerate"), "{\"count\": 2}")
                .with(as(ana)))
        .andExpect(status().isOk())
        .andExpect(header().doesNotExist(RecordApiController.SNAPSHOT_HEADER));
  }

  @Test
  void snapshotsRestoreCompareExportAndImport() throws Exception {
    String id = createBooks();
    String records = resources + "/" + id + "/records";
    String snapshots = resources.replace("/resources", "/snapshots");
    String snapshot =
        body(mockMvc
                .perform(json(post(snapshots), "{\"name\": \"Inicio\"}").with(as(ana)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.kind").value("MANUAL"))
                .andExpect(jsonPath("$.resourceCount").value(1)))
            .get("id")
            .asString();

    mockMvc.perform(delete(records + "/1").with(as(ana)));
    mockMvc.perform(json(put(records + "/2"), "{\"title\": \"Changed\"}").with(as(ana)));
    mockMvc
        .perform(get(snapshots + "/" + snapshot + "/compare").with(as(ana)))
        .andExpect(jsonPath("$.resources[0].status").value("CHANGED"))
        .andExpect(jsonPath("$.resources[0].removed").value(1))
        .andExpect(jsonPath("$.resources[0].changed").value(1))
        .andExpect(jsonPath("$.resources[0].currentCount").value(19));

    mockMvc
        .perform(post(snapshots + "/" + snapshot + "/restore").with(as(ana)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.restoredRecords").value(20))
        .andExpect(jsonPath("$.backup.action").value("RESTORE"));
    mockMvc.perform(get(records + "/1").with(as(ana))).andExpect(status().isOk());

    String file =
        mockMvc
            .perform(get(snapshots + "/" + snapshot + "/export").with(as(ana)))
            .andExpect(jsonPath("$.format").value("mocklyre.snapshot"))
            .andExpect(jsonPath("$.resources[0].records.length()").value(20))
            .andReturn()
            .getResponse()
            .getContentAsString();
    mockMvc
        .perform(json(post(snapshots + "/import"), file).with(as(ana)))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.name").value("Inicio"))
        .andExpect(jsonPath("$.recordCount").value(20));
    mockMvc
        .perform(json(post(snapshots + "/import"), "{\"format\": \"other\"}").with(as(ana)))
        .andExpect(status().isBadRequest());

    mockMvc
        .perform(
            json(patch(snapshots + "/" + snapshot), "{\"name\": \"Renombrado\"}").with(as(ana)))
        .andExpect(jsonPath("$.name").value("Renombrado"));
    mockMvc
        .perform(delete(snapshots + "/" + snapshot).with(as(ana)))
        .andExpect(status().isNoContent());
  }

  @Test
  void hidesOtherUsersResources() throws Exception {
    String id = createBooks();

    mockMvc
        .perform(get(resources + "/" + id).with(as(createUser("bob", UserRole.USER))))
        .andExpect(status().isNotFound());
  }
}
