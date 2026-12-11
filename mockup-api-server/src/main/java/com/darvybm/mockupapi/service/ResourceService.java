package com.darvybm.mockupapi.service;

import com.darvybm.mockupapi.datagen.RecordGenerator;
import com.darvybm.mockupapi.dto.request.ResourceFieldDto;
import com.darvybm.mockupapi.dto.request.ResourceRequest;
import com.darvybm.mockupapi.dto.request.WebhookPaths;
import com.darvybm.mockupapi.dto.response.ResourceDetailResponse;
import com.darvybm.mockupapi.dto.response.ResourceSummaryResponse;
import com.darvybm.mockupapi.exception.BusinessRuleException;
import com.darvybm.mockupapi.exception.ConflictException;
import com.darvybm.mockupapi.exception.InvalidField;
import com.darvybm.mockupapi.exception.InvalidFieldsException;
import com.darvybm.mockupapi.exception.ResourceInUseException;
import com.darvybm.mockupapi.exception.ResourceNotFoundException;
import com.darvybm.mockupapi.model.entity.MockResource;
import com.darvybm.mockupapi.model.entity.Project;
import com.darvybm.mockupapi.model.entity.User;
import com.darvybm.mockupapi.model.enums.FieldType;
import com.darvybm.mockupapi.model.enums.ResourceOperation;
import com.darvybm.mockupapi.repository.MockResourceRepository;
import com.darvybm.mockupapi.stream.StreamsChangedEvent;
import com.darvybm.mockupapi.webhook.WebhooksChangedEvent;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** A project's resources: their fields, routes and settings. Records are in RecordService. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ResourceService {

  /** Records a new resource starts with when the request brings none. */
  static final int GENERATED_RECORDS = 20;

  static final int MAX_RESOURCES_PER_PROJECT = 50;

  private final MockResourceRepository resources;
  private final ResourceData data;
  private final RecordGenerator generator;
  private final ProjectService projectService;
  private final Clock clock;
  private final ApplicationEventPublisher events;
  private final StreamLinks streamLinks;
  private final WebhookLinks webhookLinks;

  public List<ResourceSummaryResponse> list(UUID projectId, User owner) {
    projectService.getOwnedProject(projectId, owner);
    List<MockResource> all = resources.findAllByProjectIdOrderByBasePathAsc(projectId);
    Map<UUID, Integer> counts = data.counts(all);
    Map<UUID, List<ResourceFieldDto>> fields = new HashMap<>();
    all.forEach(resource -> fields.put(resource.getId(), data.fields(resource)));
    return all.stream()
        .map(resource ->
            new ResourceSummaryResponse(
                resource.getId(),
                resource.getName(),
                resource.getIcon(),
                resource.getBasePath(),
                List.copyOf(resource.getOperations()),
                fields.get(resource.getId()).size(),
                counts.getOrDefault(resource.getId(), 0),
                relatedPaths(resource, all, fields),
                resource.getUpdatedAt()))
        .toList();
  }

  public ResourceDetailResponse get(UUID projectId, UUID id, User owner) {
    return detail(owned(projectId, id, owner));
  }

  @Transactional
  public ResourceDetailResponse create(UUID projectId, ResourceRequest request, User owner) {
    Project project = projectService.getOwnedProject(projectId, owner);
    if (resources.countByProjectId(projectId) >= MAX_RESOURCES_PER_PROJECT) {
      throw new BusinessRuleException(
          "A project can have at most " + MAX_RESOURCES_PER_PROJECT + " resources");
    }
    if (resources.existsByProjectIdAndBasePath(projectId, request.basePath())) {
      throw new ConflictException("A resource already uses " + request.basePath());
    }
    WebhookPaths.requireFree("basePath", request.basePath());
    streamLinks.requireFreeOfStreams(projectId, request.basePath());
    MockResource resource = new MockResource(projectId);
    apply(request, resource, null);
    resources.saveAndFlush(resource);

    List<ResourceFieldDto> fields = request.fields();
    List<Map<String, Object>> records =
        request.records() == null || request.records().isEmpty()
            ? generator.generate(
                fields,
                GENERATED_RECORDS,
                project.getSettings().getDataLocale(),
                data.idsOf(projectId),
                resource.getIdField())
            : withIds(resource, fields, request.records());
    data.replaceAll(resource, checkedList(resource, records));
    return detail(resource);
  }

  /**
   * Changes a resource. Its records keep the values of the fields that stay as they were, lose
   * removed fields, and get new values for fields that are new or changed how values are made.
   */
  @Transactional
  public ResourceDetailResponse update(
      UUID projectId, UUID id, ResourceRequest request, User owner) {
    MockResource resource = owned(projectId, id, owner);
    Project project = projectService.getOwnedProject(projectId, owner);
    if (resources.existsByProjectIdAndBasePathAndIdNot(projectId, request.basePath(), id)) {
      throw new ConflictException("A resource already uses " + request.basePath());
    }
    String previousPath = resource.getBasePath();
    boolean moved = !previousPath.equals(request.basePath());
    if (moved) {
      WebhookPaths.requireFree("basePath", request.basePath());
      streamLinks.requireFreeOfStreams(projectId, request.basePath());
    }
    List<ResourceFieldDto> before = data.fields(resource);
    List<Map<String, Object>> records = data.records(resource);
    apply(request, resource, resource.getIdField());

    List<ResourceFieldDto> fields = request.fields();
    Map<String, ResourceFieldDto> previous = new HashMap<>();
    before.forEach(field -> previous.put(field.name(), field));
    List<ResourceFieldDto> changed =
        fields.stream().filter(field -> !field.equals(previous.get(field.name()))).toList();
    List<Map<String, Object>> fresh =
        changed.isEmpty()
            ? List.of()
            : generator.generate(
                changed,
                records.size(),
                project.getSettings().getDataLocale(),
                data.idsOf(projectId),
                resource.getIdField());
    List<Map<String, Object>> updated = new ArrayList<>(records.size());
    for (int i = 0; i < records.size(); i++) {
      Map<String, Object> record = new LinkedHashMap<>();
      for (ResourceFieldDto field : fields) {
        boolean same = field.equals(previous.get(field.name()));
        record.put(
            field.name(), same ? records.get(i).get(field.name()) : fresh.get(i).get(field.name()));
      }
      updated.add(record);
    }
    resource.touch(clock.instant());
    resources.saveAndFlush(resource);
    data.replaceAll(resource, checkedList(resource, updated));
    // Streams that send this resource follow it to its new path.
    if (moved && streamLinks.moveReaders(projectId, previousPath, request.basePath())) {
      events.publishEvent(new StreamsChangedEvent(projectId));
    }
    // So do the webhooks its changes trigger.
    if (moved && webhookLinks.moveListeners(projectId, previousPath, request.basePath())) {
      events.publishEvent(new WebhooksChangedEvent(projectId));
    }
    return detail(resource);
  }

  @Transactional
  public void delete(UUID projectId, UUID id, User owner) {
    MockResource resource = owned(projectId, id, owner);
    List<String> readers = streamLinks.readersOf(projectId, resource.getBasePath());
    List<String> listeners = webhookLinks.listenersOfResource(projectId, resource.getBasePath());
    if (!readers.isEmpty() || !listeners.isEmpty()) {
      throw new ResourceInUseException(readers, listeners);
    }
    resources.delete(resource);
    events.publishEvent(new StreamsChangedEvent(projectId));
  }

  /** A resource of a project the user owns. */
  public MockResource owned(UUID projectId, UUID id, User owner) {
    projectService.getOwnedProject(projectId, owner);
    return resources
        .findByIdAndProjectId(id, projectId)
        .orElseThrow(() -> ResourceNotFoundException.of("Resource", id));
  }

  public ResourceDetailResponse detail(MockResource resource) {
    return new ResourceDetailResponse(
        resource.getId(),
        resource.getProjectId(),
        resource.getName(),
        resource.getBasePath(),
        resource.getIdField(),
        resource.getIcon(),
        data.fields(resource),
        List.copyOf(resource.getOperations()),
        resource.getDefaultPageSize(),
        resource.getMaxPageSize(),
        resource.getDelayMinMs(),
        resource.getDelayMaxMs(),
        resource.getFailureRate(),
        resource.getFailureStatusCode(),
        data.count(resource),
        resource.getCreatedAt(),
        resource.getUpdatedAt());
  }

  /**
   * Records with an id each, none repeated: what a list of records must be.
   *
   * @throws BusinessRuleException otherwise
   */
  static List<Map<String, Object>> checkedList(
      MockResource resource, List<Map<String, Object>> records) {
    if (records.size() > MockResource.MAX_RECORDS) {
      throw new BusinessRuleException(
          "A resource keeps at most " + MockResource.MAX_RECORDS + " records");
    }
    Set<String> keys = new HashSet<>();
    for (Map<String, Object> record : records) {
      String key = ResourceData.keyOf(resource, record);
      if (key.isEmpty()) {
        throw new BusinessRuleException("Every record needs " + resource.getIdField());
      }
      if (key.length() > 255) {
        throw new BusinessRuleException(resource.getIdField() + " is too long in a record");
      }
      if (!keys.add(key)) {
        throw new BusinessRuleException(
            resource.getIdField() + " must not repeat: " + key + " is in two records");
      }
    }
    return records;
  }

  /** The records given, with an id for the ones that bring none. */
  private static List<Map<String, Object>> withIds(
      MockResource resource, List<ResourceFieldDto> fields, List<Map<String, Object>> given) {
    String idField = resource.getIdField();
    FieldType idType =
        fields.stream()
            .filter(field -> field.name().equals(idField))
            .map(ResourceFieldDto::type)
            .findFirst()
            .orElse(FieldType.STRING);
    long next =
        given.stream()
                .map(record -> record.get(idField))
                .filter(Number.class::isInstance)
                .mapToLong(value -> ((Number) value).longValue())
                .max()
                .orElse(0)
            + 1;
    List<Map<String, Object>> records = new ArrayList<>(given.size());
    for (Map<String, Object> record : given) {
      Map<String, Object> copy = new LinkedHashMap<>(record);
      if (copy.get(idField) == null) {
        copy.put(idField, idType == FieldType.INTEGER ? next++ : UUID.randomUUID().toString());
      }
      records.add(copy);
    }
    return records;
  }

  private void apply(ResourceRequest request, MockResource resource, @Nullable String oldIdField) {
    List<InvalidField> problems = new ArrayList<>(ResourceFieldRules.problems(request.fields()));
    String idField = idFieldOf(request, oldIdField);
    boolean identifies =
        request.fields().stream()
            .anyMatch(field -> field.name().equals(idField) && field.type().canIdentify());
    if (!identifies) {
      problems.add(
          new InvalidField("idField", "must be a top-level INTEGER, UUID or STRING field"));
    }
    int maxPageSize =
        Objects.requireNonNullElse(request.maxPageSize(), MockResource.DEFAULT_MAX_PAGE_SIZE);
    int defaultPageSize =
        Objects.requireNonNullElse(
            request.defaultPageSize(), Math.min(MockResource.DEFAULT_PAGE_SIZE, maxPageSize));
    if (defaultPageSize > maxPageSize) {
      problems.add(new InvalidField("defaultPageSize", "must be between 1 and maxPageSize"));
    }
    Integer delayMin = request.delayMinMs();
    Integer delayMax = request.delayMaxMs();
    if ((delayMin == null) != (delayMax == null)) {
      problems.add(
          new InvalidField(
              "delayMaxMs", "give both ends of the latency, or neither for the default"));
    } else if (delayMin != null && delayMin > delayMax) {
      problems.add(new InvalidField("delayMaxMs", "must not be shorter than delayMinMs"));
    }
    if (!problems.isEmpty()) {
      throw new InvalidFieldsException(problems);
    }
    resource.setName(request.name().strip());
    resource.setIcon(request.icon());
    resource.setBasePath(request.basePath());
    resource.setIdField(idField);
    resource.setFieldsJson(data.writeFields(request.fields()));
    resource.setOperations(new LinkedHashSet<ResourceOperation>(request.operations()));
    resource.setDefaultPageSize(defaultPageSize);
    resource.setMaxPageSize(maxPageSize);
    resource.setDelayMinMs(delayMin);
    resource.setDelayMaxMs(delayMax);
    resource.setFailureRate(Objects.requireNonNullElse(request.failureRate(), 0));
    resource.setFailureStatusCode(
        Objects.requireNonNullElse(
            request.failureStatusCode(), MockResource.DEFAULT_FAILURE_STATUS));
  }

  /** The id field asked for; else the current one, "id", or the first field that can identify. */
  private static String idFieldOf(ResourceRequest request, @Nullable String current) {
    if (request.idField() != null && !request.idField().isBlank()) {
      return request.idField();
    }
    List<ResourceFieldDto> fields = request.fields();
    for (String candidate : new String[] {current, "id"}) {
      if (candidate != null && fields.stream().anyMatch(field -> field.name().equals(candidate))) {
        return candidate;
      }
    }
    return fields.stream()
        .filter(field -> field.type().canIdentify())
        .map(ResourceFieldDto::name)
        .findFirst()
        .orElse("id");
  }

  /** Base paths of the resources this one points to or that point to it, in the same project. */
  private static List<String> relatedPaths(
      MockResource resource, List<MockResource> all, Map<UUID, List<ResourceFieldDto>> fields) {
    Set<String> existing = new HashSet<>();
    all.stream()
        .filter(other -> other != resource)
        .forEach(other -> existing.add(other.getBasePath()));
    Set<String> related = new LinkedHashSet<>();
    references(fields.get(resource.getId()), related);
    for (MockResource other : all) {
      if (other == resource) {
        continue;
      }
      Set<String> theirs = new HashSet<>();
      references(fields.get(other.getId()), theirs);
      if (theirs.contains(resource.getBasePath())) {
        related.add(other.getBasePath());
      }
    }
    return related.stream().filter(existing::contains).sorted(Comparator.naturalOrder()).toList();
  }

  private static void references(@Nullable List<ResourceFieldDto> fields, Set<String> out) {
    if (fields == null) {
      return;
    }
    for (ResourceFieldDto field : fields) {
      if (field.references() != null) {
        out.add(field.references());
      }
      if (field.items() != null && field.items().references() != null) {
        out.add(field.items().references());
      }
      references(field.children(), out);
    }
  }
}
