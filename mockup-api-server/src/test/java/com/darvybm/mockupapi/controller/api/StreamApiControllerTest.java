package com.darvybm.mockupapi.controller.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.endsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.darvybm.mockupapi.model.entity.User;
import com.darvybm.mockupapi.model.enums.UserRole;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

class StreamApiControllerTest extends ApiTestSupport {

  static final String SENSORS =
      """
      {"name": "Sensores", "icon": null, "path": "/sensors", "channel": "SSE",
       "status": "RUNNING", "source": "FIELDS", "template": "SENSORS", "resourcePath": null,
       "resourceMode": null, "eventsPerMinute": 120, "entityCount": 5}
      """;

  static final String ENDPOINT =
      """
      {"name": "Lecturas", "method": "%s", "pathTemplate": "%s", "enabled": true,
       "responses": [{"name": "OK", "defaultResponse": true, "statusCode": 200,
                      "contentType": "application/json", "body": "{}"}]}
      """;

  private User ana;
  private String project;
  private String streams;

  @BeforeEach
  void setUp() throws Exception {
    ana = createUser("ana", UserRole.USER);
    String projectId =
        body(mockMvc.perform(json(post("/api/projects"), "{\"name\": \"Plant\"}").with(as(ana))))
            .get("id")
            .asString();
    project = "/api/projects/" + projectId;
    streams = project + "/streams";
  }

  private JsonNode create() throws Exception {
    return body(
        mockMvc
            .perform(json(post(streams), SENSORS).with(as(ana)))
            .andExpect(status().isCreated()));
  }

  @Test
  void createsAStreamFromATemplate() throws Exception {
    JsonNode created = create();

    assertThat(created.get("controlKey").asString()).matches("ck_[0-9a-f]{24}");
    assertThat(created.get("chartField").asString()).isNotBlank();
    assertThat(created.get("recent")).hasSize(40);
    assertThat(created.get("sample").isObject()).isTrue();
    assertThat(created.get("totalPerMinute").asInt()).isEqualTo(120);
    JsonNode detail =
        body(mockMvc.perform(get(streams + "/" + created.get("id").asString()).with(as(ana))));
    assertThat(detail.get("fields").size()).isPositive();
    assertThat(detail.get("rhythm").get("mode").asString()).isEqualTo("CONSTANT");
    assertThat(detail.get("chaos").get("active")).isEmpty();
    mockMvc.perform(get(streams).with(as(ana))).andExpect(jsonPath("$[0].path").value("/sensors"));
  }

  @Test
  void rejectsTakenPathsAndBadSettings() throws Exception {
    JsonNode created = create();
    mockMvc.perform(json(post(streams), SENSORS).with(as(ana))).andExpect(status().isConflict());
    mockMvc
        .perform(json(post(streams), SENSORS.replace("/sensors", "/a/_control")).with(as(ana)))
        .andExpect(status().isBadRequest());
    mockMvc
        .perform(
            json(post(streams), SENSORS.replace("\"template\": \"SENSORS\"", "\"template\": null"))
                .with(as(ana)))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").value("template"));

    String id = created.get("id").asString();
    ObjectNode update = updateOf(body(mockMvc.perform(get(streams + "/" + id).with(as(ana)))));
    ((ObjectNode) update.get("chaos"))
        .put("duplicatePercent", 500)
        .putArray("active")
        .add("DUPLICATES");
    update.put("chartField", "nope");
    mockMvc
        .perform(json(put(streams + "/" + id), update.toString()).with(as(ana)))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[?(@.field == 'chaos.duplicatePercent')]").exists())
        .andExpect(jsonPath("$.errors[?(@.field == 'chartField')]").exists());
  }

  private ResultActions endpoint(String method, String path) throws Exception {
    return mockMvc.perform(
        json(post(project + "/endpoints"), ENDPOINT.formatted(method, path)).with(as(ana)));
  }

  private ResultActions resource(String path) throws Exception {
    return mockMvc.perform(
        json(post(project + "/resources"), ResourceApiControllerTest.BOOKS.replace("/books", path))
            .with(as(ana)));
  }

  private ResultActions stream(String path) throws Exception {
    return mockMvc.perform(json(post(streams), SENSORS.replace("/sensors", path)).with(as(ana)));
  }

  @Test
  void aPathBelongsToOneStreamEndpointOrResource() throws Exception {
    endpoint("POST", "/readings").andExpect(status().isCreated());
    resource("/books").andExpect(status().isCreated());
    stream("/readings")
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.type").value(endsWith("/path-in-use")))
        .andExpect(jsonPath("$.usedBy").value("endpoint"))
        .andExpect(jsonPath("$.route").value("POST /readings"));
    stream("/books")
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.usedBy").value("resource"))
        .andExpect(jsonPath("$.route").value("/books"));
    // A fixed path is more specific than /books/{id}, as between endpoints.
    stream("/books/live").andExpect(status().isCreated());

    stream("/sensors").andExpect(status().isCreated());
    endpoint("DELETE", "/sensors")
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.usedBy").value("stream"))
        .andExpect(jsonPath("$.route").value("/sensors"));
    endpoint("GET", "/sensors/_control/events").andExpect(status().isConflict());
    endpoint("GET", "/sensors/{id}").andExpect(status().isCreated());
    resource("/sensors").andExpect(status().isConflict());
    resource("/sensors/_control").andExpect(status().isConflict());
  }

  @Test
  void streamsFollowTheResourceTheyReadAndKeepItFromGoing() throws Exception {
    String resourceId =
        body(resource("/books").andExpect(status().isCreated())).get("id").asString();
    String created =
        SENSORS
            .replace("/sensors", "/books-feed")
            .replace("\"source\": \"FIELDS\"", "\"source\": \"RESOURCE\"")
            .replace("\"template\": \"SENSORS\"", "\"template\": null")
            .replace("\"resourcePath\": null", "\"resourcePath\": \"/books\"")
            .replace("\"resourceMode\": null", "\"resourceMode\": \"CHANGES\"");
    String streamId =
        body(mockMvc
                .perform(json(post(streams), created).with(as(ana)))
                .andExpect(status().isCreated()))
            .get("id")
            .asString();

    mockMvc
        .perform(
            json(
                    put(project + "/resources/" + resourceId),
                    ResourceApiControllerTest.BOOKS.replace("/books", "/libros"))
                .with(as(ana)))
        .andExpect(status().isOk());
    mockMvc
        .perform(get(streams + "/" + streamId).with(as(ana)))
        .andExpect(jsonPath("$.resourcePath").value("/libros"));

    mockMvc
        .perform(delete(project + "/resources/" + resourceId).with(as(ana)))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.type").value(endsWith("/resource-in-use")))
        .andExpect(jsonPath("$.streams[0]").value("/books-feed"));
    mockMvc
        .perform(delete(streams + "/" + streamId).with(as(ana)))
        .andExpect(status().isNoContent());
    mockMvc
        .perform(delete(project + "/resources/" + resourceId).with(as(ana)))
        .andExpect(status().isNoContent());
  }

  @Test
  void updatesWhatItSendsAndItsStatus() throws Exception {
    String id = create().get("id").asString();
    ObjectNode update = updateOf(body(mockMvc.perform(get(streams + "/" + id).with(as(ana)))));
    update.put("name", "Sensores 2");
    update.put("path", "/plant/sensors");
    update.put("seed", 7);
    JsonNode updated =
        body(mockMvc.perform(json(put(streams + "/" + id), update.toString()).with(as(ana))));
    assertThat(updated.get("path").asString()).isEqualTo("/plant/sensors");
    assertThat(updated.get("seed").asInt()).isEqualTo(7);

    mockMvc
        .perform(json(patch(streams + "/" + id), "{\"status\": \"PAUSED\"}").with(as(ana)))
        .andExpect(jsonPath("$.status").value("PAUSED"));
    String key = updated.get("controlKey").asString();
    JsonNode rotated =
        body(mockMvc.perform(post(streams + "/" + id + "/control-key").with(as(ana))));
    assertThat(rotated.get("controlKey").asString()).isNotEqualTo(key);
    mockMvc.perform(delete(streams + "/" + id).with(as(ana))).andExpect(status().isNoContent());
    mockMvc.perform(get(streams + "/" + id).with(as(ana))).andExpect(status().isNotFound());
  }

  @Test
  void previewsEventsAndSources() throws Exception {
    JsonNode detail =
        body(mockMvc.perform(get(streams + "/" + create().get("id").asString()).with(as(ana))));
    ObjectNode preview = jsonMapper.createObjectNode();
    preview.set("fields", detail.get("fields"));
    preview.put("entityCount", 5);
    preview.set("emitter", detail.get("emitter"));
    preview.put("seed", 2);
    JsonNode first =
        body(mockMvc.perform(json(post(streams + "/preview"), preview.toString()).with(as(ana))));
    JsonNode again =
        body(mockMvc.perform(json(post(streams + "/preview"), preview.toString()).with(as(ana))));
    assertThat(first.get("event")).isEqualTo(again.get("event"));

    ObjectNode sources = jsonMapper.createObjectNode();
    sources.set("emitter", detail.get("emitter"));
    sources.put("entityCount", 25).put("page", 1).put("size", 10);
    JsonNode page =
        body(mockMvc.perform(json(post(streams + "/sources"), sources.toString()).with(as(ana))));
    assertThat(page.get("totalElements").asInt()).isEqualTo(25);
    assertThat(page.get("content")).hasSize(10);
    assertThat(page.get("content").get(0).get("number").asInt()).isEqualTo(11);
  }

  @Test
  void playsBackAFileUploaded() throws Exception {
    String id = create().get("id").asString();
    String file =
        "{\"at\":\"2026-01-01T00:00:00Z\",\"level\":3}\\n{\"at\":\"2026-01-01T00:00:10Z\",\"level\":4}\\nbroken\\n";
    JsonNode uploaded =
        body(
            mockMvc
                .perform(
                    json(
                            post(streams + "/" + id + "/replay-files"),
                            "{\"name\": \"levels.ndjson\", \"content\": \""
                                + file.replace("\"", "\\\"")
                                + "\"}")
                        .with(as(ana)))
                .andExpect(status().isCreated()));
    assertThat(uploaded.get("events").asInt()).isEqualTo(2);
    assertThat(uploaded.get("durationSeconds").asInt()).isEqualTo(10);
    assertThat(uploaded.get("skipped")).hasSize(1);

    ObjectNode update = updateOf(body(mockMvc.perform(get(streams + "/" + id).with(as(ana)))));
    update.put("source", "REPLAY");
    update.put("chartField", "level");
    ObjectNode replay = update.putObject("replay");
    replay
        .put("from", "FILE")
        .put("id", uploaded.get("id").asString())
        .put("name", "levels.ndjson");
    replay.put("events", 0).putNull("durationSeconds");
    replay.put("timing", "ORIGINAL").put("speed", 2).put("loop", true);
    JsonNode updated =
        body(mockMvc.perform(json(put(streams + "/" + id), update.toString()).with(as(ana))));
    assertThat(updated.get("replay").get("events").asInt()).isEqualTo(2);
    assertThat(updated.get("replay").get("durationSeconds").asInt()).isEqualTo(10);
    assertThat(updated.get("sample").get("level").asInt()).isEqualTo(3);
    assertThat(updated.get("playback").get("pass").asInt()).isEqualTo(1);
    assertThat(updated.get("totalPerMinute").asInt()).isEqualTo(24);

    mockMvc
        .perform(
            json(
                    post(streams + "/" + id + "/replay-files"),
                    "{\"name\": \"x.csv\", \"content\": \"\"}")
                .with(as(ana)))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.type").value(endsWith("invalid-file")));
  }

  @Test
  void hidesOtherUsersStreams() throws Exception {
    String id = create().get("id").asString();
    User luis = createUser("luis", UserRole.USER);
    mockMvc.perform(get(streams + "/" + id).with(as(luis))).andExpect(status().isNotFound());
  }

  /** A detail as the body of a change. */
  private ObjectNode updateOf(JsonNode detail) {
    ObjectNode update = jsonMapper.createObjectNode();
    for (String name :
        new String[] {
          "name",
          "icon",
          "path",
          "channel",
          "entityCount",
          "emitter",
          "source",
          "fields",
          "fieldStates",
          "notices",
          "typeField",
          "eventName",
          "resourcePath",
          "resourceMode",
          "replay",
          "chartField",
          "unit",
          "eventsPerMinute",
          "rhythm",
          "chaos",
          "seed"
        }) {
      update.set(name, detail.get(name));
    }
    return update;
  }
}
