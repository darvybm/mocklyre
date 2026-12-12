package com.darvybm.mockupapi.service;

import com.darvybm.mockupapi.config.ConnectorProperties;
import com.darvybm.mockupapi.connector.ConnectionCodec;
import com.darvybm.mockupapi.connector.ConnectionConfig;
import com.darvybm.mockupapi.connector.ConnectorDriver;
import com.darvybm.mockupapi.connector.ConnectorException;
import com.darvybm.mockupapi.connector.ConnectorField;
import com.darvybm.mockupapi.connector.ConnectorKind;
import com.darvybm.mockupapi.connector.DestinationsChangedEvent;
import com.darvybm.mockupapi.dto.request.ConnectionRequest;
import com.darvybm.mockupapi.dto.response.ConnectionResponse;
import com.darvybm.mockupapi.dto.response.ConnectionTestResponse;
import com.darvybm.mockupapi.exception.BusinessRuleException;
import com.darvybm.mockupapi.exception.ConnectionInUseException;
import com.darvybm.mockupapi.exception.InvalidField;
import com.darvybm.mockupapi.exception.InvalidFieldsException;
import com.darvybm.mockupapi.exception.ResourceNotFoundException;
import com.darvybm.mockupapi.model.entity.Connection;
import com.darvybm.mockupapi.model.entity.User;
import com.darvybm.mockupapi.model.enums.ConnectionStatus;
import com.darvybm.mockupapi.repository.ConnectionRepository;
import com.darvybm.mockupapi.repository.DestinationRepository;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * A project's connections to outside services. Secrets are sealed when saved and never sent back; a
 * test reaches the service for real and keeps how it went.
 */
@Service
public class ConnectionService {

  private final ConnectionRepository connections;
  private final DestinationRepository destinations;
  private final ProjectService projectService;
  private final ConnectionCodec codec;
  private final ConnectorProperties properties;
  private final ApplicationEventPublisher events;
  private final TransactionTemplate transactions;
  private final Clock clock;
  private final Map<ConnectorKind.Driver, ConnectorDriver> drivers =
      new EnumMap<>(ConnectorKind.Driver.class);
  private final ExecutorService testers = Executors.newVirtualThreadPerTaskExecutor();

  public ConnectionService(
      ConnectionRepository connections,
      DestinationRepository destinations,
      ProjectService projectService,
      ConnectionCodec codec,
      ConnectorProperties properties,
      ApplicationEventPublisher events,
      PlatformTransactionManager transactionManager,
      Clock clock,
      List<ConnectorDriver> drivers) {
    this.connections = connections;
    this.destinations = destinations;
    this.projectService = projectService;
    this.codec = codec;
    this.properties = properties;
    this.events = events;
    this.transactions = new TransactionTemplate(transactionManager);
    this.clock = clock;
    drivers.forEach(driver -> this.drivers.put(driver.driver(), driver));
  }

  @Transactional(readOnly = true)
  public List<ConnectionResponse> list(UUID projectId, User owner) {
    projectService.getOwnedProject(projectId, owner);
    return connections.findAllByProjectIdOrderByCreatedAtAsc(projectId).stream()
        .map(this::response)
        .toList();
  }

  @Transactional
  public ConnectionResponse create(UUID projectId, ConnectionRequest request, User owner) {
    projectService.getOwnedProject(projectId, owner);
    ConnectorKind kind = kindOf(request.kind());
    Parts parts = parts(kind, request, Map.of());
    if (connections.countByProjectId(projectId) >= Connection.MAX_PER_PROJECT) {
      throw new BusinessRuleException(
          "A project can have at most " + Connection.MAX_PER_PROJECT + " connections");
    }
    Connection connection = new Connection(projectId, kind.name());
    apply(connection, request, parts);
    Connection saved = connections.saveAndFlush(connection);
    events.publishEvent(new DestinationsChangedEvent(projectId));
    return response(saved);
  }

  @Transactional
  public ConnectionResponse update(UUID projectId, UUID id, ConnectionRequest request, User owner) {
    Connection connection = owned(projectId, id, owner);
    if (!connection.getKind().equals(request.kind())) {
      throw new InvalidFieldsException(
          List.of(new InvalidField("kind", "a connection keeps its service")));
    }
    ConnectorKind kind = kindOf(request.kind());
    Parts parts = parts(kind, request, codec.secretsOrEmpty(connection));
    apply(connection, request, parts);
    Connection saved = connections.saveAndFlush(connection);
    events.publishEvent(new DestinationsChangedEvent(projectId));
    return response(saved);
  }

  @Transactional
  public void delete(UUID projectId, UUID id, User owner) {
    Connection connection = owned(projectId, id, owner);
    long usedBy = destinations.countByConnectionId(id);
    if (usedBy > 0) {
      throw new ConnectionInUseException(usedBy);
    }
    connections.delete(connection);
    events.publishEvent(new DestinationsChangedEvent(projectId));
  }

  /**
   * Reaches the service with the connection's settings, outside any transaction, and keeps the
   * outcome: OK with how long it took, or ERROR with why.
   */
  public ConnectionTestResponse test(UUID projectId, UUID id, User owner) {
    Connection connection = transactions.execute(status -> owned(projectId, id, owner));
    ConnectorKind kind = kindOf(connection.getKind());
    Duration timeout = Duration.ofMillis(properties.timeoutMs());
    long start = System.nanoTime();
    boolean ok;
    String message;
    try {
      ConnectionConfig config = codec.config(connection);
      List<String> missing = missing(kind, config);
      if (!missing.isEmpty()) {
        throw new ConnectorException("Missing value for " + String.join(", ", missing));
      }
      ConnectorDriver driver = drivers.get(kind.driver());
      Future<String> running = testers.submit(() -> driver.test(config, timeout));
      try {
        message = running.get(timeout.toMillis() * 2, TimeUnit.MILLISECONDS);
      } catch (TimeoutException e) {
        running.cancel(true);
        throw new ConnectorException(
            "The service did not answer within " + timeout.toMillis() + " ms", e);
      } catch (ExecutionException e) {
        throw e.getCause() instanceof Exception cause ? cause : e;
      }
      ok = true;
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      ok = false;
      message = "The test was interrupted";
    } catch (Exception e) {
      ok = false;
      message = ConnectorException.describe(e);
    }
    int latency = (int) Math.min(Integer.MAX_VALUE, (System.nanoTime() - start) / 1_000_000);
    boolean worked = ok;
    String outcome = message;
    Connection saved =
        transactions.execute(status -> {
          Connection fresh = owned(projectId, id, owner);
          fresh.setStatus(worked ? ConnectionStatus.OK : ConnectionStatus.ERROR);
          fresh.setLastError(worked ? null : clip(outcome));
          fresh.setLastTestedAt(clock.instant());
          Connection stored = connections.saveAndFlush(fresh);
          events.publishEvent(new DestinationsChangedEvent(projectId));
          return stored;
        });
    return new ConnectionTestResponse(ok, clip(message), latency, response(saved));
  }

  // ------------------------------------------------------------------ parts

  /** The settings and secrets a request leaves, checked against what the service asks for. */
  private record Parts(Map<String, Object> settings, Map<String, String> secrets) {}

  private Parts parts(ConnectorKind kind, ConnectionRequest request, Map<String, String> saved) {
    List<InvalidField> problems = new ArrayList<>();
    Map<String, Object> settings = new LinkedHashMap<>();
    Map<String, String> secrets = new LinkedHashMap<>(saved);
    for (ConnectorField field : kind.fields()) {
      String at = "settings." + field.key();
      if (field.secret()) {
        String value = request.secrets().get(field.key());
        if (value != null && !value.isEmpty()) {
          if (value.length() > ConnectorField.MAX_TEXT) {
            problems.add(
                new InvalidField("secrets." + field.key(), "must be up to 2000 characters"));
          } else {
            secrets.put(field.key(), value);
          }
        }
        continue;
      }
      Object value = request.settings().get(field.key());
      if (value == null || (value instanceof String text && text.isBlank())) {
        continue;
      }
      switch (field.type()) {
        case NUMBER -> {
          Integer number = number(value);
          if (number == null || number < 1 || number > 65_535) {
            problems.add(new InvalidField(at, "must be a whole number between 1 and 65535"));
          } else {
            settings.put(field.key(), number);
          }
        }
        case SWITCH -> {
          if (value instanceof Boolean on) {
            settings.put(field.key(), on);
          } else {
            problems.add(new InvalidField(at, "must be true or false"));
          }
        }
        case SELECT -> {
          if (field.options().contains(String.valueOf(value))) {
            settings.put(field.key(), String.valueOf(value));
          } else {
            problems.add(
                new InvalidField(at, "must be one of " + String.join(", ", field.options())));
          }
        }
        case TEXT -> {
          String text = String.valueOf(value).strip();
          if (text.length() > ConnectorField.MAX_TEXT) {
            problems.add(new InvalidField(at, "must be up to 2000 characters"));
          } else {
            settings.put(field.key(), text);
          }
        }
      }
    }
    if (!problems.isEmpty()) {
      throw new InvalidFieldsException(problems);
    }
    // Only the service's secret fields stay, even from what was saved.
    secrets.keySet().removeIf(key -> kind.fields().stream().noneMatch(f -> f.key().equals(key)));
    return new Parts(settings, secrets);
  }

  private void apply(Connection connection, ConnectionRequest request, Parts parts) {
    connection.setName(request.name().strip());
    connection.setSettingsJson(codec.writeSettings(parts.settings()));
    connection.setSealedSecrets(codec.seal(parts.secrets()));
    // What changed has not been tested.
    connection.setStatus(ConnectionStatus.UNTESTED);
    connection.setLastError(null);
    connection.setLastTestedAt(null);
  }

  private static List<String> missing(ConnectorKind kind, ConnectionConfig config) {
    return kind.fields().stream()
        .filter(field -> field.required() && config.text(field) == null)
        .map(ConnectorField::key)
        .toList();
  }

  private static Integer number(Object value) {
    if (value instanceof Number number) {
      double exact = number.doubleValue();
      return exact == Math.rint(exact) ? (int) exact : null;
    }
    try {
      return Integer.parseInt(String.valueOf(value).strip());
    } catch (NumberFormatException e) {
      return null;
    }
  }

  private static ConnectorKind kindOf(String name) {
    return ConnectorKind.of(name)
        .orElseThrow(
            () -> new InvalidFieldsException(List.of(new InvalidField("kind", "unknown service"))));
  }

  // ------------------------------------------------------------------ reading

  Connection owned(UUID projectId, UUID id, User owner) {
    projectService.getOwnedProject(projectId, owner);
    return connections
        .findByIdAndProjectId(id, projectId)
        .orElseThrow(() -> ResourceNotFoundException.of("Connection", id));
  }

  private ConnectionResponse response(Connection connection) {
    Map<String, String> secrets = codec.secretsOrEmpty(connection);
    List<String> set =
        ConnectorKind.of(connection.getKind())
            .map(kind ->
                kind.fields().stream()
                    .filter(field -> field.secret() && secrets.containsKey(field.key()))
                    .map(ConnectorField::key)
                    .toList())
            .orElse(List.of());
    return new ConnectionResponse(
        connection.getId(),
        connection.getName(),
        connection.getKind(),
        codec.settings(connection),
        set,
        connection.getStatus(),
        connection.getLastError(),
        connection.getLastTestedAt(),
        (int) destinations.countByConnectionId(connection.getId()),
        connection.getCreatedAt());
  }

  private static String clip(String text) {
    return text.length() > 480 ? text.substring(0, 480) + "..." : text;
  }
}
