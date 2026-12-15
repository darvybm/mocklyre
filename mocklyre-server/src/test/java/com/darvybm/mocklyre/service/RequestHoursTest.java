package com.darvybm.mocklyre.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.darvybm.mocklyre.engine.EngineResponse;
import com.darvybm.mocklyre.engine.IncomingRequest;
import com.darvybm.mocklyre.engine.MockRequestHandledEvent;
import com.darvybm.mocklyre.model.entity.Project;
import com.darvybm.mocklyre.model.entity.User;
import com.darvybm.mocklyre.model.enums.UserRole;
import com.darvybm.mocklyre.repository.ProjectRepository;
import com.darvybm.mocklyre.repository.UserRepository;
import com.darvybm.mocklyre.support.IntegrationTest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/** The traffic of the last day, counted in memory and saved together. */
@IntegrationTest
@Transactional
class RequestHoursTest {

  private static final Instant NOW = Instant.parse("2026-12-14T10:30:00Z");

  @Autowired NamedParameterJdbcTemplate jdbc;
  @Autowired TransactionTemplate transactions;
  @Autowired UserRepository users;
  @Autowired ProjectRepository projects;

  private RequestHours hours;
  private UUID projectId;

  @BeforeEach
  void setUp() {
    hours = new RequestHours(jdbc, transactions, Clock.fixed(NOW, ZoneOffset.UTC), true);
    User owner =
        users.saveAndFlush(
            new User("Hora", "hora", "hora@example.com", "{noop}Secret123", UserRole.USER));
    projectId = projects.saveAndFlush(new Project(owner, "Horas", null)).getId();
  }

  private MockRequestHandledEvent request(UUID project, int status, long ms, Instant at) {
    return new MockRequestHandledEvent(
        project,
        null,
        null,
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

  /** Many more than the inspector keeps, from many at once. */
  @Test
  void countsEveryRequest() {
    try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
      for (int i = 0; i < 3_000; i++) {
        int one = i;
        pool.submit(() -> hours.count(request(projectId, one % 3 == 0 ? 500 : 200, 5, NOW)));
      }
    }
    hours.flush();
    hours.count(request(projectId, 200, 5, NOW));
    hours.flush();
    hours.flush();

    assertThat(hours.lastDay(projectId)).containsExactly(new RequestHours.Hour(0, 2_001, 1_000));
  }

  @Test
  void showsTheLastDayOnlyAndForgetsTheRest() {
    hours.count(request(projectId, 200, 1, NOW.minus(Duration.ofHours(23))));
    hours.count(request(projectId, 200, 1, NOW.minus(Duration.ofHours(24))));
    hours.flush();

    assertThat(hours.lastDay(projectId)).containsExactly(new RequestHours.Hour(23, 1, 0));
    hours.dropOld();
    assertThat(
            jdbc.queryForObject(
                "SELECT count(*) FROM request_hours WHERE project_id = :id",
                Map.of("id", projectId),
                Integer.class))
        .isEqualTo(1);
  }

  @Test
  void tellsTheLatencyOfMostRequests() {
    assertThat(hours.p95OfLastDay(projectId)).isNull();
    for (int ms = 1; ms <= 100; ms++) {
      hours.count(request(projectId, ms % 2 == 0 ? 200 : 404, ms, NOW));
    }
    hours.flush();
    assertThat(hours.p95OfLastDay(projectId)).isEqualTo(95);
  }

  /** A project deleted meanwhile does not keep the others from being saved. */
  @Test
  void leavesOutProjectsThatAreGone() {
    hours.count(request(UUID.randomUUID(), 200, 1, NOW));
    hours.count(request(projectId, 200, 1, NOW));
    hours.flush();
    assertThat(hours.lastDay(projectId)).containsExactly(new RequestHours.Hour(0, 1, 0));
  }

  @ParameterizedTest
  @CsvSource({
    "0,0",
    "7,7",
    "99,99",
    "104,100",
    "105,110",
    "1234,1200",
    "9999,10000",
    "60000,60000"
  })
  void roundsToTwoDigits(long ms, int rounded) {
    assertThat(RequestHours.rounded(ms)).isEqualTo(rounded);
  }
}
