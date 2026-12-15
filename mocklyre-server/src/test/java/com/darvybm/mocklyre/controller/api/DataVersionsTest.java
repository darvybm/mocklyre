package com.darvybm.mocklyre.controller.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.darvybm.mocklyre.model.entity.User;
import com.darvybm.mocklyre.model.enums.UserRole;
import com.darvybm.mocklyre.service.DatasetSweeper;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import tools.jackson.databind.JsonNode;

/**
 * Data versions: replacing a whole list writes a new dataset and moves the resource to it, the old
 * one becomes the automatic snapshot without being copied, and what nobody points to is swept in
 * the background. Also the streaming imports and exports built on them.
 */
class DataVersionsTest extends ApiTestSupport {

  private static final String BOOKS =
      """
      {"name": "Libros", "icon": null, "basePath": "/books",
       "operations": ["LIST", "GET", "CREATE"],
       "fields": [
         {"name": "id", "type": "INTEGER", "generator": null, "args": [], "required": true,
          "unique": true, "references": null},
         {"name": "title", "type": "STRING", "generator": "book.title", "args": [],
          "required": true, "unique": false, "references": null}
       ],
       "records": [{"id": 1, "title": "Uno"}, {"id": 2, "title": "Dos"}, {"id": 3, "title": "Tres"}]}
      """;

  @Autowired private JdbcTemplate jdbc;
  @Autowired private DatasetSweeper sweeper;

  private User ana;
  private String project;
  private String mock;
  private String resource;
  private String records;

  @BeforeEach
  void setUp() throws Exception {
    ana = createUser("ana", UserRole.USER);
    JsonNode created =
        body(
            mockMvc.perform(
                json(post("/api/projects"), "{\"name\": \"Biblioteca\"}").with(as(ana))));
    project = "/api/projects/" + created.get("id").asString();
    mock = "/m/" + created.get("publicId").asString();
    JsonNode books = body(mockMvc.perform(json(post(project + "/resources"), BOOKS).with(as(ana))));
    resource = project + "/resources/" + books.get("id").asString();
    records = resource + "/records";
  }

  private UUID liveDataset() {
    return jdbc.queryForObject(
        "SELECT live_dataset FROM resources WHERE base_path = '/books'", UUID.class);
  }

  private int rows(UUID dataset) {
    return jdbc.queryForObject(
        "SELECT count(*) FROM resource_records WHERE dataset = ?", Integer.class, dataset);
  }

  @Test
  void aDraftIsNotSavedUntilItIsCreated() throws Exception {
    int before = rows(liveDataset());

    JsonNode draft = body(mockMvc.perform(post(records + "/draft").with(as(ana))));
    assertThat(draft.has("title")).isTrue();
    assertThat(draft.has("id")).isFalse();
    assertThat(rows(liveDataset())).isEqualTo(before);

    JsonNode created = body(mockMvc.perform(json(post(records), draft.toString()).with(as(ana))));
    assertThat(created.get("id").isNull()).isFalse();
    assertThat(created.get("title")).isEqualTo(draft.get("title"));
    assertThat(rows(liveDataset())).isEqualTo(before + 1);
  }

  @Test
  void regeneratingKeepsTheOldListAsTheSnapshotWithoutCopyingIt() throws Exception {
    UUID before = liveDataset();
    String snapshotId =
        mockMvc
            .perform(json(post(records + "/regenerate"), "{\"count\": 2500}").with(as(ana)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.recordCount").value(2500))
            .andReturn()
            .getResponse()
            .getHeader(RecordApiController.SNAPSHOT_HEADER);

    // The resource moved to a new dataset; the old rows are where they were, kept by the snapshot.
    assertThat(liveDataset()).isNotEqualTo(before);
    assertThat(rows(before)).isEqualTo(3);
    assertThat(
            jdbc.queryForObject(
                "SELECT count(*) FROM snapshot_records WHERE snapshot_id = ?::uuid",
                Integer.class,
                snapshotId))
        .isZero();
    String snapshot = project + "/snapshots/" + snapshotId;
    mockMvc
        .perform(get(project + "/snapshots").with(as(ana)))
        .andExpect(jsonPath("$[0].recordCount").value(3));
    mockMvc
        .perform(get(snapshot + "/compare").with(as(ana)))
        .andExpect(jsonPath("$.resources[0].snapshotCount").value(3))
        .andExpect(jsonPath("$.resources[0].currentCount").value(2500));

    // Restoring copies it back inside the database and keeps the snapshot as it was.
    mockMvc.perform(post(snapshot + "/restore").with(as(ana))).andExpect(status().isOk());
    mockMvc.perform(get(mock + "/books")).andExpect(header().string("X-Total-Count", "3"));
    assertThat(rows(before)).isEqualTo(3);
    mockMvc
        .perform(get(snapshot + "/export").with(as(ana)))
        .andExpect(jsonPath("$.resources[0].records.length()").value(3));
  }

  @Test
  void aBulkDeleteMovesTheRecordsApartAndCanPutThemBack() throws Exception {
    String snapshotId =
        mockMvc
            .perform(json(post(records + "/bulk-delete"), "{\"ids\": [1, 3]}").with(as(ana)))
            .andExpect(status().is2xxSuccessful())
            .andReturn()
            .getResponse()
            .getHeader(RecordApiController.SNAPSHOT_HEADER);
    mockMvc.perform(get(mock + "/books")).andExpect(header().string("X-Total-Count", "1"));

    String snapshot = project + "/snapshots/" + snapshotId;
    mockMvc
        .perform(get(snapshot + "/compare").with(as(ana)))
        .andExpect(jsonPath("$.resources[0].removed").value(2))
        .andExpect(jsonPath("$.resources[0].added").value(0));
    mockMvc.perform(post(snapshot + "/restore").with(as(ana))).andExpect(status().isOk());
    mockMvc
        .perform(get(mock + "/books?sort=id"))
        .andExpect(header().string("X-Total-Count", "3"))
        .andExpect(jsonPath("$[0].title").value("Uno"));
  }

  @Test
  void importsStreamToReplaceOrAppendAndAnErrorChangesNothing() throws Exception {
    String file =
        IntStream.rangeClosed(1, 3000)
            .mapToObj(i -> "{\"id\": " + i + ", \"title\": \"Libro " + i + "\"}")
            .collect(Collectors.joining(",", "[", "]"));
    mockMvc
        .perform(json(post(records + "/import"), file).with(as(ana)))
        .andExpect(status().isOk())
        .andExpect(header().exists(RecordApiController.SNAPSHOT_HEADER))
        .andExpect(jsonPath("$.recordCount").value(3000));

    mockMvc
        .perform(
            json(post(records + "/import?mode=APPEND"), "{\"id\": 3001, \"title\": \"Otro\"}")
                .with(as(ana)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.recordCount").value(3001));

    // A key already in the list, or a repeated one, undoes the whole import.
    mockMvc
        .perform(
            json(post(records + "/import?mode=APPEND"), "[{\"id\": 5000}, {\"id\": 7}]")
                .with(as(ana)))
        .andExpect(status().isUnprocessableEntity());
    mockMvc
        .perform(json(post(records + "/import"), "[{\"id\": 1}, {\"id\": 1}]").with(as(ana)))
        .andExpect(status().isUnprocessableEntity());
    mockMvc
        .perform(json(post(records + "/import"), "[{\"id\": 1}, 2]").with(as(ana)))
        .andExpect(status().isBadRequest());
    mockMvc.perform(get(mock + "/books")).andExpect(header().string("X-Total-Count", "3001"));
  }

  @Test
  void copyKeepsTextThatLooksLikeItsSeparators() throws Exception {
    String tricky = "tab\\there, line\\nbreak, back\\\\slash, quote \\\" and ñandú";
    mockMvc
        .perform(json(put(records), "[{\"id\": 1, \"title\": \"" + tricky + "\"}]").with(as(ana)))
        .andExpect(status().isOk());
    mockMvc
        .perform(get(mock + "/books/1"))
        .andExpect(
            jsonPath("$.title").value("tab\there, line\nbreak, back\\slash, quote \" and ñandú"));
  }

  @Test
  void theSweeperDeletesWhatNobodyPointsTo() throws Exception {
    mockMvc
        .perform(
            json(
                    put(project + "/settings"),
                    """
                    {"paginationStyle": "PAGE", "responseEnvelope": "NONE",
                     "namingConvention": "CAMEL_CASE", "errorFormat": "PROBLEM_DETAILS",
                     "autoSnapshots": false}
                    """)
                .with(as(ana)))
        .andExpect(status().isOk());
    UUID before = liveDataset();
    mockMvc
        .perform(json(post(records + "/regenerate"), "{\"count\": 12000}").with(as(ana)))
        .andExpect(status().isOk());
    UUID after = liveDataset();
    mockMvc
        .perform(json(post(records + "/regenerate"), "{\"count\": 5}").with(as(ana)))
        .andExpect(status().isOk());

    // Without automatic snapshots both old lists go to the trash and leave a chunk at a time.
    assertThat(rows(before) + rows(after)).isEqualTo(12_003);
    sweeper.sweepOnce();
    assertThat(rows(before)).isZero();
    assertThat(rows(after)).isZero();
    assertThat(jdbc.queryForObject("SELECT count(*) FROM dataset_trash", Integer.class)).isZero();
    mockMvc.perform(get(mock + "/books")).andExpect(header().string("X-Total-Count", "5"));
  }

  @Test
  void projectFilesStreamTheirRecordsBothWays() throws Exception {
    mockMvc
        .perform(json(post(records + "/regenerate"), "{\"count\": 2000}").with(as(ana)))
        .andExpect(status().isOk());
    for (String format : new String[] {"JSON", "YAML"}) {
      byte[] file =
          mockMvc
              .perform(
                  json(
                          post(project + "/export/file"),
                          "{\"items\": null, \"records\": true, \"format\": \"" + format + "\"}")
                      .with(as(ana)))
              .andExpect(status().isOk())
              .andExpect(
                  header()
                      .string(
                          "Content-Disposition",
                          org.hamcrest.Matchers.containsString("biblioteca")))
              .andReturn()
              .getResponse()
              .getContentAsByteArray();

      // As a new project, from the file sent as it is.
      JsonNode imported =
          body(
              mockMvc
                  .perform(
                      multipart("/api/projects/import/file")
                          .file(new MockMultipartFile("file", "biblioteca", null, file))
                          .file(
                              new MockMultipartFile(
                                  "options",
                                  "",
                                  MediaType.APPLICATION_JSON_VALUE,
                                  "{\"preview\": false, \"actions\": {}}"
                                      .getBytes(StandardCharsets.UTF_8)))
                          .with(as(ana)))
                  .andDo(
                      org.springframework.test.web.servlet.result.MockMvcResultHandlers.print()));
      String copy = "/api/projects/" + imported.get("projectId").asString();
      JsonNode resources = body(mockMvc.perform(get(copy + "/resources").with(as(ana))));
      assertThat(resources.get(0).get("recordCount").asInt()).as(format).isEqualTo(2000);
    }
  }
}
