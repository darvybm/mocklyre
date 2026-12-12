package com.darvybm.mockupapi.service;

import com.darvybm.mockupapi.connector.ConnectorKind;
import com.darvybm.mockupapi.connector.DestinationRuntime;
import com.darvybm.mockupapi.connector.DestinationsChangedEvent;
import com.darvybm.mockupapi.connector.SqlTables;
import com.darvybm.mockupapi.dto.request.DestinationRequest;
import com.darvybm.mockupapi.dto.response.DestinationResponse;
import com.darvybm.mockupapi.exception.BusinessRuleException;
import com.darvybm.mockupapi.exception.InvalidField;
import com.darvybm.mockupapi.exception.InvalidFieldsException;
import com.darvybm.mockupapi.exception.ResourceNotFoundException;
import com.darvybm.mockupapi.model.entity.Connection;
import com.darvybm.mockupapi.model.entity.Destination;
import com.darvybm.mockupapi.model.entity.User;
import com.darvybm.mockupapi.model.enums.RecordChange;
import com.darvybm.mockupapi.repository.ConnectionRepository;
import com.darvybm.mockupapi.repository.DestinationRepository;
import com.darvybm.mockupapi.repository.MockResourceRepository;
import com.darvybm.mockupapi.repository.MockStreamRepository;
import com.darvybm.mockupapi.repository.MockWebhookRepository;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Where a stream's events, a resource's record changes and a webhook's deliveries are also sent.
 * Each kind of owner has its own list; the rules are the same for the three.
 */
@Service
@RequiredArgsConstructor
public class DestinationService {

  /** Whose destinations a request is about. */
  public enum Owner {
    STREAM,
    RESOURCE,
    WEBHOOK
  }

  private final DestinationRepository destinations;
  private final ConnectionRepository connections;
  private final MockStreamRepository streams;
  private final MockResourceRepository resources;
  private final MockWebhookRepository webhooks;
  private final ProjectService projectService;
  private final DestinationRuntime runtime;
  private final ApplicationEventPublisher events;

  @Transactional(readOnly = true)
  public List<DestinationResponse> list(UUID projectId, Owner kind, UUID ownerId, User owner) {
    checkOwner(projectId, kind, ownerId, owner);
    return ownedBy(kind, ownerId).stream().map(this::response).toList();
  }

  @Transactional
  public DestinationResponse create(
      UUID projectId, Owner kind, UUID ownerId, DestinationRequest request, User owner) {
    checkOwner(projectId, kind, ownerId, owner);
    Connection connection = check(projectId, kind, request);
    if (ownedBy(kind, ownerId).size() >= Destination.MAX_PER_OWNER) {
      throw new BusinessRuleException(
          "At most " + Destination.MAX_PER_OWNER + " destinations each");
    }
    Destination destination =
        new Destination(
            projectId,
            kind == Owner.STREAM ? ownerId : null,
            kind == Owner.RESOURCE ? ownerId : null,
            kind == Owner.WEBHOOK ? ownerId : null);
    apply(destination, kind, connection, request);
    destination.setSentCount(0);
    Destination saved = destinations.saveAndFlush(destination);
    events.publishEvent(new DestinationsChangedEvent(projectId));
    return response(saved);
  }

  @Transactional
  public DestinationResponse update(
      UUID projectId, Owner kind, UUID ownerId, UUID id, DestinationRequest request, User owner) {
    checkOwner(projectId, kind, ownerId, owner);
    Destination destination = owned(kind, ownerId, id);
    Connection connection = check(projectId, kind, request);
    apply(destination, kind, connection, request);
    runtime.sentCount(id).ifPresent(destination::setSentCount);
    Destination saved = destinations.saveAndFlush(destination);
    events.publishEvent(new DestinationsChangedEvent(projectId));
    return response(saved);
  }

  @Transactional
  public void delete(UUID projectId, Owner kind, UUID ownerId, UUID id, User owner) {
    checkOwner(projectId, kind, ownerId, owner);
    destinations.delete(owned(kind, ownerId, id));
    events.publishEvent(new DestinationsChangedEvent(projectId));
  }

  // ------------------------------------------------------------------ checks

  /** The request's connection, once the request fits what its service takes. */
  private Connection check(UUID projectId, Owner kind, DestinationRequest request) {
    List<InvalidField> problems = new ArrayList<>();
    Connection connection =
        connections.findByIdAndProjectId(request.connectionId(), projectId).orElse(null);
    if (connection == null) {
      problems.add(new InvalidField("connectionId", "unknown connection"));
      throw new InvalidFieldsException(problems);
    }
    ConnectorKind service = ConnectorKind.of(connection.getKind()).orElseThrow();
    if (!service.formats().contains(request.format())) {
      problems.add(
          new InvalidField(
              "format", "must be one of " + names(service.formats()) + " for this service"));
    }
    if (!service.compressions().contains(request.compression())) {
      problems.add(
          new InvalidField(
              "compression",
              "must be one of " + names(service.compressions()) + " for this service"));
    }
    if (service.driver() == ConnectorKind.Driver.SQL
        && !SqlTables.valid(request.target().strip())) {
      problems.add(
          new InvalidField(
              "target",
              "must be a table name of letters, digits and underscores, or schema.table"));
    }
    if (kind == Owner.RESOURCE && request.operations() != null && request.operations().isEmpty()) {
      problems.add(
          new InvalidField("operations", "pick at least one change: CREATED, UPDATED or DELETED"));
    }
    if (!problems.isEmpty()) {
      throw new InvalidFieldsException(problems);
    }
    return connection;
  }

  private static String names(Set<? extends Enum<?>> values) {
    return values.stream().map(Enum::name).sorted().collect(Collectors.joining(", "));
  }

  private static void apply(
      Destination destination, Owner kind, Connection connection, DestinationRequest request) {
    destination.setConnectionId(connection.getId());
    destination.setEnabled(request.enabled());
    destination.setTarget(request.target().strip());
    destination.setFormat(request.format());
    String key = request.partitionKey() == null ? null : request.partitionKey().strip();
    destination.setPartitionKey(key == null || key.isEmpty() ? null : key);
    destination.setBatchSize(request.batchSize());
    destination.setBatchIntervalMs(request.batchIntervalMs());
    destination.setCompression(request.compression());
    // A resource has no chaos of its own to pass on.
    destination.setApplyChaos(kind != Owner.RESOURCE && request.applyChaos());
    if (kind == Owner.RESOURCE) {
      Set<RecordChange> changes =
          request.operations() == null
              ? EnumSet.allOf(RecordChange.class)
              : EnumSet.copyOf(request.operations());
      destination.setOperations(changes.stream().map(Enum::name).collect(Collectors.joining(",")));
    } else {
      destination.setOperations(null);
    }
  }

  private void checkOwner(UUID projectId, Owner kind, UUID ownerId, User owner) {
    projectService.getOwnedProject(projectId, owner);
    boolean exists =
        switch (kind) {
          case STREAM -> streams.findByIdAndProjectId(ownerId, projectId).isPresent();
          case RESOURCE -> resources.findByIdAndProjectId(ownerId, projectId).isPresent();
          case WEBHOOK -> webhooks.findByIdAndProjectId(ownerId, projectId).isPresent();
        };
    if (!exists) {
      throw ResourceNotFoundException.of(
          switch (kind) {
            case STREAM -> "Stream";
            case RESOURCE -> "Resource";
            case WEBHOOK -> "Webhook";
          },
          ownerId);
    }
  }

  private List<Destination> ownedBy(Owner kind, UUID ownerId) {
    return switch (kind) {
      case STREAM -> destinations.findAllByStreamIdOrderByCreatedAtAsc(ownerId);
      case RESOURCE -> destinations.findAllByResourceIdOrderByCreatedAtAsc(ownerId);
      case WEBHOOK -> destinations.findAllByWebhookIdOrderByCreatedAtAsc(ownerId);
    };
  }

  private Destination owned(Owner kind, UUID ownerId, UUID id) {
    return ownedBy(kind, ownerId).stream()
        .filter(destination -> destination.getId().equals(id))
        .findFirst()
        .orElseThrow(() -> ResourceNotFoundException.of("Destination", id));
  }

  private DestinationResponse response(Destination destination) {
    DestinationRuntime.Stats stats = runtime.stats(destination);
    return new DestinationResponse(
        destination.getId(),
        destination.getConnectionId(),
        destination.isEnabled(),
        destination.getTarget(),
        destination.getFormat(),
        destination.getPartitionKey(),
        destination.getBatchSize(),
        destination.getBatchIntervalMs(),
        destination.getCompression(),
        destination.isApplyChaos(),
        operations(destination.getOperations()),
        stats.status(),
        stats.sentCount(),
        stats.sentPerMinute(),
        stats.lastError(),
        destination.getCreatedAt());
  }

  private static @Nullable List<RecordChange> operations(@Nullable String saved) {
    if (saved == null) {
      return null;
    }
    return Arrays.stream(saved.split(","))
        .filter(name -> !name.isBlank())
        .map(RecordChange::valueOf)
        .sorted()
        .toList();
  }
}
