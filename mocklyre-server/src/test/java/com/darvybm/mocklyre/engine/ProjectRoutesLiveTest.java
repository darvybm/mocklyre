package com.darvybm.mocklyre.engine;

import static org.assertj.core.api.Assertions.assertThat;

import com.darvybm.mocklyre.dto.request.AuthSettingsRequest;
import com.darvybm.mocklyre.dto.request.EndpointRequest;
import com.darvybm.mocklyre.dto.request.ProjectRequest;
import com.darvybm.mocklyre.dto.request.ProjectSettingsRequest;
import com.darvybm.mocklyre.dto.request.ResourceRequest;
import com.darvybm.mocklyre.dto.request.ScenarioCreateRequest;
import com.darvybm.mocklyre.dto.response.ProjectResponse;
import com.darvybm.mocklyre.model.entity.User;
import com.darvybm.mocklyre.model.enums.ErrorFormat;
import com.darvybm.mocklyre.model.enums.NamingConvention;
import com.darvybm.mocklyre.model.enums.PaginationStyle;
import com.darvybm.mocklyre.model.enums.ResponseEnvelope;
import com.darvybm.mocklyre.model.enums.ScenarioPreset;
import com.darvybm.mocklyre.model.enums.UserRole;
import com.darvybm.mocklyre.repository.ProjectRepository;
import com.darvybm.mocklyre.repository.UserRepository;
import com.darvybm.mocklyre.service.MockEndpointService;
import com.darvybm.mocklyre.service.ProjectService;
import com.darvybm.mocklyre.service.ResourceService;
import com.darvybm.mocklyre.service.ScenarioService;
import jakarta.persistence.EntityManagerFactory;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

/** Routes are kept in memory, yet every change to a project is seen by the very next request. */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class ProjectRoutesLiveTest {

  private static final String ORIGIN = "https://tienda.example.com";

  @LocalServerPort int port;
  @Autowired UserRepository users;
  @Autowired ProjectRepository projectRows;
  @Autowired ProjectService projects;
  @Autowired MockEndpointService endpoints;
  @Autowired ResourceService resources;
  @Autowired ScenarioService scenarios;
  @Autowired ProjectRoutesCache routes;
  @Autowired ProjectRoutesLoader loader;
  @Autowired TransactionTemplate transactions;
  @Autowired EntityManagerFactory entityManagers;
  @Autowired JsonMapper mapper;

  private final HttpClient http =
      HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();
  private User owner;
  private UUID projectId;
  private String publicId;

  @BeforeEach
  void setUp() {
    String name = "routes" + UUID.randomUUID().toString().substring(0, 8);
    owner =
        users.saveAndFlush(
            new User("Routes", name, name + "@example.com", "{noop}Secret123", UserRole.USER));
    ProjectResponse project = projects.create(new ProjectRequest("Rutas", null, null, null), owner);
    projectId = project.id();
    publicId = project.publicId();
  }

  @AfterEach
  void tearDown() {
    projectRows.findAllByOwnerId(owner.getId()).forEach(p -> projects.delete(p.getId(), owner));
    users.delete(owner);
  }

  /** An endpoint at /saludo that says something, with a header and one conditional response. */
  private EndpointRequest greeting(String body, String header, String role) {
    return mapper.readValue(
        """
        {"name": "Saludo", "description": null, "method": "GET", "pathTemplate": "/saludo",
         "enabled": true, "expiresAt": null, "authMode": "INHERIT", "auth": null,
         "responses": [
           {"name": "Normal", "defaultResponse": true, "priority": 0, "matchMode": "ALL",
            "statusCode": 200, "contentType": "text/plain", "headers": {"X-Turno": "%s"},
            "body": "%s", "templated": false, "delayMinMs": 0, "delayMaxMs": 0,
            "failureRate": 0, "failureStatusCode": 503, "rules": []},
           {"name": "Por rol", "defaultResponse": false, "priority": 1, "matchMode": "ALL",
            "statusCode": 202, "contentType": "text/plain", "headers": {}, "body": "rol",
            "templated": false, "delayMinMs": 0, "delayMaxMs": 0, "failureRate": 0,
            "failureStatusCode": 503,
            "rules": [{"source": "HEADER", "key": "X-Role", "operator": "EQUALS",
                       "value": "%s"}]}
         ]}
        """
            .formatted(header, body, role),
        EndpointRequest.class);
  }

  private ResourceRequest books(String basePath, String operations) {
    return mapper.readValue(
        """
        {"name": "Libros", "icon": null, "basePath": "%s", "operations": [%s],
         "fields": [{"name": "id", "type": "INTEGER", "generator": null, "args": [],
                     "required": true, "unique": true, "references": null}],
         "records": [{"id": 1}]}
        """
            .formatted(basePath, operations),
        ResourceRequest.class);
  }

  private HttpResponse<String> get(String path, String... headers) throws Exception {
    HttpRequest.Builder request =
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/m/" + publicId + path));
    if (headers.length > 0) {
      request.headers(headers);
    }
    return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
  }

  @Test
  void aProjectIsReadOnceUntilSomethingChanges() {
    UUID id = endpoints.create(projectId, greeting("hola", "a", "admin"), owner).id();
    ProjectRoutes first = routes.of(publicId).orElseThrow();
    assertThat(routes.of(publicId).orElseThrow()).isSameAs(first);

    // What changes in another project leaves this one as it is.
    UUID other = projects.create(new ProjectRequest("Otro", null, null, null), owner).id();
    endpoints.create(other, greeting("otro", "a", "admin"), owner);
    assertThat(routes.of(publicId).orElseThrow()).isSameAs(first);

    endpoints.setEnabled(projectId, id, false, owner);
    ProjectRoutes second = routes.of(publicId).orElseThrow();
    assertThat(second).isNotSameAs(first);
    assertThat(second.endpoints()).isEmpty();
  }

  @Test
  void aChangedEndpointAnswersAtOnce() throws Exception {
    assertThat(get("/saludo").statusCode()).isEqualTo(404);
    UUID id = endpoints.create(projectId, greeting("hola", "a", "admin"), owner).id();
    assertThat(get("/saludo").body()).isEqualTo("hola");
    assertThat(get("/saludo", "X-Role", "admin").statusCode()).isEqualTo(202);

    endpoints.update(projectId, id, greeting("adiós", "b", "editor"), owner);
    assertThat(get("/saludo").body()).isEqualTo("adiós");
    assertThat(get("/saludo").headers().firstValue("X-Turno")).contains("b");
    assertThat(get("/saludo", "X-Role", "admin").statusCode()).isEqualTo(200);
    assertThat(get("/saludo", "X-Role", "editor").statusCode()).isEqualTo(202);

    endpoints.setEnabled(projectId, id, false, owner);
    assertThat(get("/saludo").statusCode()).isEqualTo(404);
    endpoints.setEnabled(projectId, id, true, owner);
    assertThat(get("/saludo").statusCode()).isEqualTo(200);

    endpoints.delete(projectId, id, owner);
    assertThat(get("/saludo").statusCode()).isEqualTo(404);
  }

  /** Headers and origins live in collections of their own: changing only them counts too. */
  @Test
  void aChangeInAPartAloneIsSeen() throws Exception {
    UUID id = endpoints.create(projectId, greeting("hola", "a", "admin"), owner).id();
    assertThat(get("/saludo").headers().firstValue("X-Turno")).contains("a");
    transactions.executeWithoutResult(status ->
        projectRows.findById(projectId).orElseThrow().getEndpoints().stream()
            .filter(endpoint -> endpoint.getId().equals(id))
            .flatMap(endpoint -> endpoint.getResponses().stream())
            .filter(response -> response.isDefaultResponse())
            .forEach(response -> response.getHeaders().put("X-Turno", "z")));
    assertThat(get("/saludo").headers().firstValue("X-Turno")).contains("z");

    projects.updateSettings(projectId, settings(List.of("https://otra.example.com")), owner);
    assertThat(get("/saludo", "Origin", ORIGIN).headers().firstValue("Access-Control-Allow-Origin"))
        .isEmpty();
    projects.updateSettings(projectId, settings(List.of(ORIGIN)), owner);
    assertThat(get("/saludo", "Origin", ORIGIN).headers().firstValue("Access-Control-Allow-Origin"))
        .contains(ORIGIN);
  }

  private static ProjectSettingsRequest settings(List<String> origins) {
    return new ProjectSettingsRequest(
        PaginationStyle.PAGE,
        ResponseEnvelope.DATA_META,
        NamingConvention.CAMEL_CASE,
        ErrorFormat.PROBLEM_DETAILS,
        true,
        origins,
        0);
  }

  @Test
  void theProjectsAccessAndAddressChangeAtOnce() throws Exception {
    endpoints.create(projectId, greeting("hola", "a", "admin"), owner);
    assertThat(get("/saludo").statusCode()).isEqualTo(200);

    projects.updateAuth(
        projectId,
        mapper.readValue(
            """
            {"type": "API_KEY", "apiKeyHeader": "X-Llave", "apiKeyValue": "llave-secreta"}
            """,
            AuthSettingsRequest.class),
        owner);
    assertThat(get("/saludo").statusCode()).isEqualTo(401);
    assertThat(get("/saludo", "X-Llave", "llave-secreta").statusCode()).isEqualTo(200);

    String before = publicId;
    publicId = projects.regeneratePublicId(projectId, owner).publicId();
    assertThat(get("/saludo", "X-Llave", "llave-secreta").statusCode()).isEqualTo(200);
    String now = publicId;
    publicId = before;
    assertThat(get("/saludo", "X-Llave", "llave-secreta").statusCode()).isEqualTo(404);

    publicId = now;
    projects.delete(projectId, owner);
    assertThat(get("/saludo").statusCode()).isEqualTo(404);
  }

  @Test
  void aChangedResourceAnswersAtOnce() throws Exception {
    UUID id = resources.create(projectId, books("/libros", "\"LIST\", \"GET\""), owner).id();
    assertThat(get("/libros/1").statusCode()).isEqualTo(200);
    EndpointRequest reader =
        mapper.readValue(
            """
            {"name": "Primero", "description": null, "method": "GET", "pathTemplate": "/primero",
             "enabled": true, "expiresAt": null, "authMode": "INHERIT", "auth": null,
             "responses": [
               {"name": "Normal", "defaultResponse": true, "priority": 0, "matchMode": "ALL",
                "statusCode": 200, "contentType": "application/json", "headers": {},
                "body": null, "templated": false, "delayMinMs": 0, "delayMaxMs": 0,
                "failureRate": 0, "failureStatusCode": 503, "rules": [],
                "source": {"resourcePath": "/libros", "action": "GET", "key": "1"}}
             ]}
            """,
            EndpointRequest.class);
    endpoints.create(projectId, reader, owner);
    assertThat(get("/primero").statusCode()).isEqualTo(200);

    resources.update(projectId, id, books("/obras", "\"LIST\""), owner);
    assertThat(get("/libros").statusCode()).isEqualTo(404);
    assertThat(get("/obras").statusCode()).isEqualTo(200);
    assertThat(get("/obras/1").statusCode()).isNotEqualTo(200);
    // The endpoint that reads it followed it to its new path.
    assertThat(get("/primero").statusCode()).isEqualTo(200);
  }

  @Test
  void aScenarioIsFollowedAtOnce() throws Exception {
    endpoints.create(projectId, greeting("hola", "a", "admin"), owner);
    assertThat(get("/saludo").statusCode()).isEqualTo(200);
    UUID id =
        scenarios
            .create(
                projectId,
                new ScenarioCreateRequest("Sin sesión", "sin-sesion", ScenarioPreset.LOGGED_OUT),
                owner)
            .id();
    assertThat(get("/saludo").statusCode()).isEqualTo(200);
    assertThat(get("/saludo", "X-Mocklyre-Scenario", "SIN-SESION").statusCode()).isEqualTo(401);

    scenarios.activate(projectId, id, owner);
    assertThat(get("/saludo").statusCode()).isEqualTo(401);
    assertThat(get("/saludo", "X-Mocklyre-Scenario", "otro").statusCode()).isEqualTo(200);
    scenarios.deactivate(projectId, owner);
    assertThat(get("/saludo").statusCode()).isEqualTo(200);
    scenarios.delete(projectId, id, owner);
    assertThat(get("/saludo", "X-Mocklyre-Scenario", "sin-sesion").statusCode()).isEqualTo(200);
  }

  /** What was read just before a change is not kept after it, however many are reading. */
  @Test
  void neverAnswersWithWhatWasThereBeforeAChange() throws Exception {
    UUID id = endpoints.create(projectId, greeting("0", "a", "admin"), owner).id();
    AtomicBoolean done = new AtomicBoolean();
    List<Future<?>> readers = new ArrayList<>();
    // Platform threads: readers that never block would hold every carrier of the virtual threads
    // on a small machine, and the server, which answers on virtual threads, could not answer.
    try (ExecutorService pool = Executors.newFixedThreadPool(4)) {
      for (int i = 0; i < 4; i++) {
        readers.add(
            pool.submit(() -> {
              while (!done.get()) {
                routes.of(publicId);
              }
            }));
      }
      try {
        for (int i = 1; i <= 40; i++) {
          endpoints.update(projectId, id, greeting("v" + i, "a", "admin"), owner);
          assertThat(get("/saludo").body()).isEqualTo("v" + i);
        }
      } finally {
        done.set(true);
      }
      for (Future<?> reader : readers) {
        reader.get();
      }
    }
  }

  /** Reading a project takes a handful of queries, however many endpoints it has. */
  @Test
  void aLargeProjectIsReadInAFewQueries() {
    for (int i = 0; i < 30; i++) {
      EndpointRequest one = greeting("hola", "a", "admin");
      endpoints.create(
          projectId,
          new EndpointRequest(
              one.name(),
              one.description(),
              one.method(),
              "/saludo/" + i,
              true,
              null,
              one.authMode(),
              one.responses()),
          owner);
    }
    Statistics statistics = entityManagers.unwrap(SessionFactory.class).getStatistics();
    statistics.setStatisticsEnabled(true);
    try {
      // The count is of the whole server, and the inspector and the usage of the endpoints are
      // saved in the background now and then: the fewest of a few reads is the load's own.
      long fewest = Long.MAX_VALUE;
      for (int attempt = 0; attempt < 3; attempt++) {
        statistics.clear();
        assertThat(loader.load(publicId).orElseThrow().endpoints()).hasSize(30);
        fewest = Math.min(fewest, statistics.getPrepareStatementCount());
      }
      assertThat(fewest).isLessThanOrEqualTo(8);
    } finally {
      statistics.setStatisticsEnabled(false);
    }
  }
}
