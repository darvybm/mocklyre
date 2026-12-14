package com.darvybm.mocklyre.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.darvybm.mocklyre.model.entity.Project;
import com.darvybm.mocklyre.model.entity.RequestLog;
import com.darvybm.mocklyre.model.entity.User;
import com.darvybm.mocklyre.model.enums.UserRole;
import com.darvybm.mocklyre.repository.ProjectRepository;
import com.darvybm.mocklyre.repository.RequestLogRepository;
import com.darvybm.mocklyre.repository.UserRepository;
import com.darvybm.mocklyre.support.IntegrationTest;
import jakarta.persistence.EntityManager;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

/** The inspector's requests, kept in memory and saved together, with its own transactions. */
@IntegrationTest
class RequestLogStoreTest {

  private static final Instant NOW = Instant.parse("2026-12-14T10:30:00Z");
  private static final long PLENTY = 100_000_000;

  @Autowired RequestLogRepository logs;
  @Autowired ProjectRepository projects;
  @Autowired UserRepository users;
  @Autowired EntityManager entities;
  @Autowired PlatformTransactionManager database;

  /** Whether the database can be reached. */
  private final AtomicBoolean up = new AtomicBoolean(true);

  private User owner;
  private UUID projectId;
  private UUID otherId;
  private RequestLogStore store;

  @BeforeEach
  void setUp() {
    String name = "logs" + UUID.randomUUID().toString().substring(0, 8);
    owner =
        users.saveAndFlush(
            new User("Logs", name, name + "@example.com", "{noop}Secret123", UserRole.USER));
    projectId = projects.saveAndFlush(new Project(owner, "Uno", null)).getId();
    otherId = projects.saveAndFlush(new Project(owner, "Dos", null)).getId();
    store = store(PLENTY);
  }

  @AfterEach
  void tearDown() {
    projects.deleteAll(projects.findAllByOwnerId(owner.getId()));
    users.delete(owner);
  }

  private RequestLogStore store(long maxBytes) {
    PlatformTransactionManager manager =
        new PlatformTransactionManager() {
          @Override
          public TransactionStatus getTransaction(TransactionDefinition definition) {
            if (!up.get()) {
              throw new CannotCreateTransactionException("No connection");
            }
            return database.getTransaction(definition);
          }

          @Override
          public void commit(TransactionStatus status) {
            database.commit(status);
          }

          @Override
          public void rollback(TransactionStatus status) {
            database.rollback(status);
          }
        };
    return new RequestLogStore(
        logs,
        projects,
        entities,
        new TransactionTemplate(manager),
        Clock.fixed(NOW, ZoneOffset.UTC),
        true,
        maxBytes);
  }

  private static RequestLog request(UUID project, int number, String endpointName, String body) {
    return RequestLog.builder()
        .projectId(project)
        .endpointName(endpointName)
        .method("GET")
        .path("/" + number)
        .query("[]")
        .requestHeaders("[]")
        .requestBody(body)
        .responseHeaders("[]")
        .status(200)
        .handledAt(NOW.plusMillis(number))
        .build();
  }

  private void add(UUID project, int from, int to) {
    IntStream.range(from, to).forEach(i -> store.add(request(project, i, null, null)));
  }

  private List<String> saved(UUID project) {
    return logs.findAll().stream()
        .filter(log -> log.getProjectId().equals(project))
        .sorted((a, b) -> a.getHandledAt().compareTo(b.getHandledAt()))
        .map(RequestLog::getPath)
        .toList();
  }

  private static List<String> paths(int from, int to) {
    return IntStream.range(from, to).mapToObj(i -> "/" + i).toList();
  }

  @Test
  void waitsInMemoryUntilSomeoneReads() {
    add(projectId, 0, 3);
    add(otherId, 0, 2);
    assertThat(saved(projectId)).isEmpty();

    store.flush(projectId);
    assertThat(saved(projectId)).isEqualTo(paths(0, 3));
    assertThat(saved(otherId)).isEmpty();

    store.flush();
    assertThat(saved(otherId)).isEqualTo(paths(0, 2));
  }

  @Test
  void savesOnlyTheOnesKeptOfABurst() {
    add(projectId, 0, RequestLogStore.KEEP + 300);
    store.flush();
    assertThat(saved(projectId)).isEqualTo(paths(300, RequestLogStore.KEEP + 300));

    add(projectId, 800, 820);
    store.flush();
    store.sweep();
    assertThat(saved(projectId)).isEqualTo(paths(320, 820));
  }

  @Test
  void dropsTheOnesTooOld() {
    store.add(request(projectId, (int) -Duration.ofDays(8).toMillis(), null, null));
    add(projectId, 1, 2);
    store.flush();
    store.sweep();
    assertThat(saved(projectId)).isEqualTo(paths(1, 2));
  }

  /** Adding, saving and reading at once neither lose a request nor save it twice. */
  @Test
  void losesNoneWithManyAtOnce() {
    try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
      for (int i = 0; i < RequestLogStore.KEEP; i++) {
        int number = i;
        pool.submit(() -> store.add(request(projectId, number, null, null)));
        if (i % 20 == 0) {
          pool.submit(() -> store.flush(projectId));
        }
      }
    }
    store.flush();
    assertThat(saved(projectId)).isEqualTo(paths(0, RequestLogStore.KEEP));
  }

  @Test
  void savesThemLaterWhenTheDatabaseIsAway() {
    up.set(false);
    add(projectId, 0, 5);
    store.flush();
    add(projectId, 5, 8);
    store.flush();
    up.set(true);
    store.flush();
    assertThat(saved(projectId)).isEqualTo(paths(0, 8));
  }

  @Test
  void oneTheDatabaseRefusesDoesNotTakeTheOthers() {
    add(projectId, 0, 2);
    store.add(request(projectId, 2, "x".repeat(101), null));
    add(projectId, 3, 5);
    store.flush();
    assertThat(saved(projectId)).containsExactly("/0", "/1", "/3", "/4");
  }

  /** The project that takes the most gives up its oldest ones; the quiet one keeps all. */
  @Test
  void takesOnlySoMuchMemory() {
    store = store(100_000);
    add(otherId, 0, 3);
    for (int i = 0; i < 50; i++) {
      store.add(request(projectId, i, null, "x".repeat(5_000)));
    }
    store.flush();
    assertThat(saved(otherId)).isEqualTo(paths(0, 3));
    assertThat(saved(projectId)).isNotEmpty().hasSizeLessThan(10).endsWith("/49");

    // What was saved leaves its room.
    for (int i = 50; i < 55; i++) {
      store.add(request(projectId, i, null, "x".repeat(5_000)));
    }
    store.flush();
    assertThat(saved(projectId)).containsAll(paths(50, 55));
  }

  @Test
  void clearsTheOnesThatWaitToo() {
    add(projectId, 0, 2);
    store.flush();
    add(projectId, 2, 4);
    store.clear(projectId);
    store.flush();
    assertThat(saved(projectId)).isEmpty();
  }

  @Test
  void leavesOutAProjectThatIsGone() {
    UUID gone = UUID.randomUUID();
    add(gone, 0, 2);
    add(projectId, 0, 2);
    store.flush();
    assertThat(saved(gone)).isEmpty();
    assertThat(saved(projectId)).isEqualTo(paths(0, 2));
  }
}
