package com.darvybm.mocklyre.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.darvybm.mocklyre.dto.request.EndpointRequest;
import com.darvybm.mocklyre.dto.request.ProjectRequest;
import com.darvybm.mocklyre.dto.request.ResponseRequest;
import com.darvybm.mocklyre.engine.EngineResponse;
import com.darvybm.mocklyre.engine.IncomingRequest;
import com.darvybm.mocklyre.engine.MockRequestHandledEvent;
import com.darvybm.mocklyre.model.entity.User;
import com.darvybm.mocklyre.model.enums.HttpMethod;
import com.darvybm.mocklyre.model.enums.UserRole;
import com.darvybm.mocklyre.repository.UserRepository;
import com.darvybm.mocklyre.support.IntegrationTest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/** The usage of the endpoints, counted in memory and saved together. */
@IntegrationTest
@Transactional
class EndpointUsageStoreTest {

  private static final Instant NOW = Instant.parse("2026-12-14T10:30:00Z");
  private static final LocalDate TODAY = LocalDate.parse("2026-12-14");

  @Autowired NamedParameterJdbcTemplate jdbc;
  @Autowired TransactionTemplate transactions;
  @Autowired UserRepository users;
  @Autowired ProjectService projects;
  @Autowired MockEndpointService endpoints;

  private EndpointUsageStore usage;
  private UUID projectId;
  private UUID endpointId;
  private UUID responseId;

  @BeforeEach
  void setUp() {
    usage = new EndpointUsageStore(jdbc, transactions, Clock.fixed(NOW, ZoneOffset.UTC), true);
    User owner =
        users.saveAndFlush(
            new User("Uso", "uso", "uso@example.com", "{noop}Secret123", UserRole.USER));
    projectId = projects.create(new ProjectRequest("Uso", null), owner).id();
    ResponseRequest response =
        new ResponseRequest(
            "Ok",
            true,
            1,
            null,
            200,
            "application/json",
            Map.of(),
            "[]",
            false,
            0,
            0,
            0,
            null,
            null);
    var endpoint =
        endpoints.create(
            projectId,
            new EndpointRequest(
                "Ping", null, HttpMethod.GET, "/ping", true, null, null, List.of(response)),
            owner);
    endpointId = endpoint.id();
    responseId = endpoint.responses().getFirst().id();
  }

  private static MockRequestHandledEvent request(
      UUID project, UUID endpoint, UUID response, int status, long ms, Instant at) {
    return new MockRequestHandledEvent(
        project,
        endpoint,
        response,
        null,
        null,
        List.of(),
        "GET",
        "/",
        status,
        ms,
        at,
        new IncomingRequest("GET", "/", new HttpHeaders(), Map.of(), null),
        new EngineResponse(status, new HttpHeaders(), new byte[0]));
  }

  @Test
  void countsEveryRequestOfManyAtOnce() {
    try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
      for (int i = 0; i < 3_000; i++) {
        int status = i % 3 == 0 ? 500 : 200;
        pool.submit(() -> usage.count(request(projectId, endpointId, responseId, status, 2, NOW)));
      }
    }
    assertThat(usage.since(projectId, TODAY)).isEmpty();
    usage.flush();
    usage.count(request(projectId, endpointId, responseId, 200, 2, NOW));
    usage.count(request(projectId, endpointId, null, 429, 1, NOW));
    usage.flush();

    assertThat(usage.since(projectId, TODAY))
        .containsExactlyInAnyOrder(
            new EndpointUsageStore.Row(endpointId, responseId, TODAY, 3_001, 1_000, 6_002),
            new EndpointUsageStore.Row(endpointId, EndpointUsageStore.NONE, TODAY, 1, 1, 1));
  }

  /** An endpoint deleted meanwhile does not keep the others from being saved. */
  @Test
  void leavesOutEndpointsThatAreGone() {
    usage.count(request(projectId, UUID.randomUUID(), responseId, 200, 1, NOW));
    usage.count(request(UUID.randomUUID(), endpointId, responseId, 200, 1, NOW));
    usage.count(request(projectId, null, null, 404, 1, NOW));
    usage.count(request(projectId, endpointId, responseId, 200, 1, NOW));
    usage.flush();
    assertThat(usage.since(projectId, TODAY))
        .containsExactly(new EndpointUsageStore.Row(endpointId, responseId, TODAY, 1, 0, 1));
  }

  @Test
  void dropsTheDaysNoReportShows() {
    LocalDate last = TODAY.minusDays(EndpointUsageStore.KEEP_DAYS);
    for (int days : List.of(0, EndpointUsageStore.KEEP_DAYS, EndpointUsageStore.KEEP_DAYS + 1)) {
      usage.count(
          request(projectId, endpointId, responseId, 200, 1, NOW.minus(Duration.ofDays(days))));
    }
    usage.flush();
    usage.dropOld();
    assertThat(usage.since(projectId, TODAY.minusDays(60)))
        .extracting(EndpointUsageStore.Row::day)
        .containsExactlyInAnyOrder(TODAY, last);
  }
}
