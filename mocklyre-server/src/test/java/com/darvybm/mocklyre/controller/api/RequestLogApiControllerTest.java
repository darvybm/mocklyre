package com.darvybm.mocklyre.controller.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.darvybm.mocklyre.dto.request.AuthSettingsRequest;
import com.darvybm.mocklyre.dto.request.EndpointRequest;
import com.darvybm.mocklyre.dto.request.ProjectRequest;
import com.darvybm.mocklyre.dto.request.ResponseRequest;
import com.darvybm.mocklyre.model.entity.RequestLog;
import com.darvybm.mocklyre.model.entity.User;
import com.darvybm.mocklyre.model.enums.AuthMode;
import com.darvybm.mocklyre.model.enums.AuthType;
import com.darvybm.mocklyre.model.enums.HttpMethod;
import com.darvybm.mocklyre.model.enums.UserRole;
import com.darvybm.mocklyre.repository.RequestLogRepository;
import com.darvybm.mocklyre.service.MockEndpointService;
import com.darvybm.mocklyre.service.ProjectService;
import com.darvybm.mocklyre.service.RequestLogService;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import tools.jackson.databind.JsonNode;

class RequestLogApiControllerTest extends ApiTestSupport {

  @Autowired private ProjectService projectService;
  @Autowired private MockEndpointService endpointService;
  @Autowired private RequestLogRepository logs;

  private User ana;
  private UUID projectId;
  private String mock;
  private String api;

  @BeforeEach
  void setUp() {
    ana = createUser("ana", UserRole.USER);
    var project = projectService.create(new ProjectRequest("Bookstore", null), ana);
    projectId = project.id();
    mock = "/m/" + project.publicId();
    api = "/api/projects/" + projectId + "/requests";
    endpointService.create(
        projectId,
        new EndpointRequest(
            "List books",
            null,
            HttpMethod.GET,
            "/books",
            true,
            null,
            null,
            List.of(response("All books"))),
        ana);
  }

  private static ResponseRequest response(String name) {
    return new ResponseRequest(
        name,
        true,
        1,
        null,
        200,
        "application/json",
        Map.of("X-Mock", "yes"),
        "[]",
        false,
        0,
        0,
        0,
        null,
        null);
  }

  @Test
  void recordsEachAnsweredRequestWithWhatAnsweredIt() throws Exception {
    mockMvc.perform(get(mock + "/books?page=2"));

    mockMvc
        .perform(get(api).with(as(ana)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.length()").value(1))
        .andExpect(jsonPath("$[0].method").value("GET"))
        .andExpect(jsonPath("$[0].path").value("/books"))
        .andExpect(jsonPath("$[0].query").value("page=2"))
        .andExpect(jsonPath("$[0].status").value(200))
        .andExpect(jsonPath("$[0].endpointName").value("List books"))
        .andExpect(jsonPath("$[0].responseName").value("All books"));
  }

  @Test
  void keepsHeadersAndBodiesWithCredentialsMasked() throws Exception {
    mockMvc.perform(
        get(mock + "/books")
            .header(HttpHeaders.AUTHORIZATION, "Bearer abcdefghijklmnop")
            .header("X-Api-Key", "short")
            .header("X-Trace", "42"));
    UUID logId = logs.findTop500ByProjectIdOrderByHandledAtDesc(projectId).getFirst().getId();

    JsonNode detail = body(mockMvc.perform(get(api + "/" + logId).with(as(ana))));

    assertThat(header(detail.get("requestHeaders"), "Authorization")).isEqualTo("Bearer ••••mnop");
    assertThat(header(detail.get("requestHeaders"), "X-Api-Key")).isEqualTo("••••");
    assertThat(header(detail.get("requestHeaders"), "X-Trace")).isEqualTo("42");
    assertThat(header(detail.get("responseHeaders"), "X-Mock")).isEqualTo("yes");
    assertThat(detail.get("responseBody").asString()).isEqualTo("[]");
    assertThat(detail.get("responseBodyTruncated").asBoolean()).isFalse();
  }

  /** Their names say nothing: only the project and the endpoint know they carry a key. */
  @Test
  void masksTheKeysOfTheProjectAndTheEndpoint() throws Exception {
    projectService.updateAuth(
        projectId,
        new AuthSettingsRequest(AuthType.API_KEY, "X-Puerta", "clave-secreta-1", null, null, null),
        ana);
    endpointService.create(
        projectId,
        new EndpointRequest(
            "Guarded",
            null,
            HttpMethod.GET,
            "/guarded",
            true,
            null,
            AuthMode.CUSTOM,
            new AuthSettingsRequest(
                AuthType.API_KEY, "X-Llavero", "clave-secreta-2", null, null, null),
            List.of(response("Open"))),
        ana);

    mockMvc
        .perform(
            get(mock + "/guarded")
                .header("X-Puerta", "clave-secreta-1")
                .header("X-Llavero", "clave-secreta-2"))
        .andExpect(status().isOk());

    JsonNode recorded = body(mockMvc.perform(get(api).with(as(ana)))).get(0);
    assertThat(recorded.get("endpointName").asString()).isEqualTo("Guarded");
    assertThat(recorded.get("responseName").asString()).isEqualTo("Open");
    JsonNode detail =
        body(mockMvc.perform(get(api + "/" + recorded.get("id").asString()).with(as(ana))));
    assertThat(header(detail.get("requestHeaders"), "X-Puerta")).isEqualTo("••••ta-1");
    assertThat(header(detail.get("requestHeaders"), "X-Llavero")).isEqualTo("••••ta-2");
  }

  @Test
  void keepsWhatFitsOfLargeOrUnusualBodies() throws Exception {
    String large = "ñ".repeat(RequestLogService.MAX_BODY_CHARS);
    mockMvc.perform(post(mock + "/books").content("a\0b"));
    mockMvc.perform(post(mock + "/books").content(large));
    mockMvc.perform(post(mock + "/books").content(large + "ñ"));

    JsonNode list = body(mockMvc.perform(get(api).with(as(ana))));
    List<JsonNode> newestFirst = new ArrayList<>();
    for (JsonNode request : list) {
      newestFirst.add(
          body(mockMvc.perform(get(api + "/" + request.get("id").asString()).with(as(ana)))));
    }

    assertThat(newestFirst)
        .extracting(request -> request.get("requestBody").asString())
        .containsExactly(large, large, "a\uFFFDb");
    assertThat(newestFirst)
        .extracting(request -> request.get("requestBodyTruncated").asBoolean())
        .containsExactly(true, false, false);
  }

  @Test
  void reportsUsagePerEndpointAndDay() throws Exception {
    mockMvc.perform(get(mock + "/books"));
    mockMvc.perform(get(mock + "/books"));
    mockMvc.perform(get(mock + "/authors"));
    String usage = "/api/projects/" + projectId + "/usage";

    mockMvc
        .perform(get(usage).with(as(ana)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.days.length()").value(7))
        .andExpect(jsonPath("$.endpoints.length()").value(1))
        .andExpect(jsonPath("$.endpoints[0].requests").value(2))
        .andExpect(jsonPath("$.endpoints[0].errors").value(0))
        .andExpect(jsonPath("$.endpoints[0].daily.length()").value(7))
        .andExpect(jsonPath("$.endpoints[0].daily[6]").value(2))
        .andExpect(jsonPath("$.endpoints[0].responses[0].count").value(2));

    // Usage outlives the inspector's logs.
    mockMvc.perform(delete(api).with(as(ana))).andExpect(status().isNoContent());
    mockMvc
        .perform(get(usage + "?days=30").with(as(ana)))
        .andExpect(jsonPath("$.endpoints[0].requests").value(2))
        .andExpect(jsonPath("$.endpoints[0].daily[29]").value(2));
    mockMvc.perform(get(usage + "?days=0").with(as(ana))).andExpect(status().isBadRequest());
    mockMvc
        .perform(get(usage).with(as(createUser("bob", UserRole.USER))))
        .andExpect(status().isNotFound());
  }

  @Test
  void recordsRejectedRequestsToo() throws Exception {
    mockMvc.perform(get(mock + "/authors"));

    mockMvc
        .perform(get(api).with(as(ana)))
        .andExpect(jsonPath("$[0].status").value(404))
        .andExpect(jsonPath("$[0].endpointName").doesNotExist());
  }

  @Test
  void dropsRequestsBeyondTheLimitOrTooOld() {
    Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
    log(now.minus(Duration.ofDays(8)));
    log(now.minusSeconds(20));
    log(now.minusSeconds(10));
    log(now);

    logs.prune(projectId, now.minus(Duration.ofDays(7)), 2);

    assertThat(logs.findTop500ByProjectIdOrderByHandledAtDesc(projectId))
        .extracting(RequestLog::getHandledAt)
        .containsExactly(now, now.minusSeconds(10));
  }

  @Test
  void clearsTheRequests() throws Exception {
    mockMvc.perform(get(mock + "/books"));

    mockMvc.perform(delete(api).with(as(ana))).andExpect(status().isNoContent());

    mockMvc.perform(get(api).with(as(ana))).andExpect(jsonPath("$.length()").value(0));
  }

  @Test
  void opensALiveStream() throws Exception {
    mockMvc.perform(get(api + "/stream").with(as(ana))).andExpect(request().asyncStarted());
  }

  @Test
  void hidesOtherUsersRequests() throws Exception {
    User bob = createUser("bob", UserRole.USER);

    mockMvc.perform(get(api).with(as(bob))).andExpect(status().isNotFound());
    mockMvc.perform(get(api + "/stream").with(as(bob))).andExpect(status().isNotFound());
  }

  @Test
  void findsRequestsByTextInBodiesAndHeaders() throws Exception {
    mockMvc.perform(
        post(mock + "/books")
            .contentType("application/json")
            .content("{\"email\": \"lucia@example.com\"}"));
    mockMvc.perform(get(mock + "/books").header("X-Trace", "trace-77"));
    mockMvc.perform(get(mock + "/books"));

    mockMvc
        .perform(get(api).param("text", "LUCIA@example").with(as(ana)))
        .andExpect(jsonPath("$.length()").value(1))
        .andExpect(jsonPath("$[0].method").value("POST"));
    mockMvc
        .perform(get(api).param("text", "trace-77").with(as(ana)))
        .andExpect(jsonPath("$.length()").value(1));
    mockMvc
        .perform(get(api).param("text", "100%").with(as(ana)))
        .andExpect(jsonPath("$.length()").value(0));
  }

  @Test
  void filtersByEndpointOrUnmatchedRequests() throws Exception {
    mockMvc.perform(get(mock + "/books"));
    mockMvc.perform(get(mock + "/authors"));
    // Newest first: the unmatched /authors request, then /books.
    String endpointId =
        body(mockMvc.perform(get(api).with(as(ana)))).get(1).get("endpointId").asString();

    mockMvc
        .perform(get(api).param("endpointId", endpointId).with(as(ana)))
        .andExpect(jsonPath("$.length()").value(1))
        .andExpect(jsonPath("$[0].path").value("/books"));
    mockMvc
        .perform(get(api).param("unmatched", "true").with(as(ana)))
        .andExpect(jsonPath("$.length()").value(1))
        .andExpect(jsonPath("$[0].path").value("/authors"));
  }

  @Test
  void filtersByTime() throws Exception {
    Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
    log(now.minus(Duration.ofHours(3)));
    log(now.minusSeconds(30));

    mockMvc
        .perform(get(api).param("from", now.minus(Duration.ofHours(1)).toString()).with(as(ana)))
        .andExpect(jsonPath("$.length()").value(1));
    mockMvc
        .perform(
            get(api)
                .param("from", now.minus(Duration.ofHours(4)).toString())
                .param("to", now.minus(Duration.ofHours(2)).toString())
                .with(as(ana)))
        .andExpect(jsonPath("$.length()").value(1));
  }

  private RequestLog log(Instant handledAt) {
    return logs.saveAndFlush(
        RequestLog.builder()
            .projectId(projectId)
            .method("GET")
            .path("/books")
            .query("[]")
            .requestHeaders("[]")
            .status(200)
            .responseHeaders("[]")
            .handledAt(handledAt)
            .build());
  }

  private static String header(JsonNode pairs, String name) {
    for (JsonNode pair : pairs) {
      if (pair.get("name").asString().equalsIgnoreCase(name)) {
        return pair.get("value").asString();
      }
    }
    return null;
  }
}
