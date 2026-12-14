package com.darvybm.mockupapi.service;

import com.darvybm.mockupapi.datagen.RecordGenerator;
import com.darvybm.mockupapi.dto.request.ResourceFieldDto;
import com.darvybm.mockupapi.dto.response.PageResponse;
import com.darvybm.mockupapi.dto.response.ResourceDetailResponse;
import com.darvybm.mockupapi.exception.BusinessRuleException;
import com.darvybm.mockupapi.exception.ConflictException;
import com.darvybm.mockupapi.exception.ResourceNotFoundException;
import com.darvybm.mockupapi.model.entity.MockRecord;
import com.darvybm.mockupapi.model.entity.MockResource;
import com.darvybm.mockupapi.model.entity.Project;
import com.darvybm.mockupapi.model.entity.Snapshot;
import com.darvybm.mockupapi.model.entity.User;
import com.darvybm.mockupapi.model.enums.FieldType;
import com.darvybm.mockupapi.model.enums.SnapshotAction;
import com.darvybm.mockupapi.repository.MockRecordRepository;
import com.darvybm.mockupapi.repository.MockResourceRepository;
import java.text.Normalizer;
import java.time.Clock;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The records of a resource, as the console edits them. Changes that replace or delete several
 * records take an automatic snapshot first; the result says which, so the app can offer to undo.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class RecordService {

  static final int MAX_LIST_SIZE = 100;

  /** A change and the automatic snapshot taken before it, if any. */
  public record Changed<T>(T result, @Nullable UUID snapshotId) {

    static <T> Changed<T> of(T result, Optional<Snapshot> snapshot) {
      return new Changed<>(result, snapshot.map(Snapshot::getId).orElse(null));
    }
  }

  private final ResourceService resourceService;
  private final SnapshotService snapshotService;
  private final ProjectService projectService;
  private final MockResourceRepository resources;
  private final MockRecordRepository records;
  private final ResourceData data;
  private final RecordGenerator generator;
  private final Clock clock;

  /**
   * A page of records, optionally only those whose values contain the text. A record whose id is
   * exactly the text comes first, so a related record can be found by its id.
   */
  public PageResponse<Map<String, Object>> list(
      UUID projectId, UUID id, int page, int size, @Nullable String query, User owner) {
    MockResource resource = resourceService.owned(projectId, id, owner);
    List<Map<String, Object>> all = data.records(resource);
    String term = normalize(query == null ? "" : query.strip());
    List<Map<String, Object>> matching =
        term.isEmpty()
            ? all
            : all.stream()
                .filter(record -> normalize(data.write(record)).contains(term))
                .sorted(
                    Comparator.comparing(
                        record -> !normalize(ResourceData.keyOf(resource, record)).equals(term)))
                .toList();
    int pageSize = Math.clamp(size, 1, MAX_LIST_SIZE);
    int pageNumber = Math.max(0, page);
    int from = (int) Math.min((long) pageNumber * pageSize, matching.size());
    int to = Math.min(from + pageSize, matching.size());
    return new PageResponse<>(
        matching.subList(from, to),
        pageNumber,
        pageSize,
        matching.size(),
        (matching.size() + pageSize - 1) / pageSize);
  }

  public List<Map<String, Object>> export(UUID projectId, UUID id, User owner) {
    return data.records(resourceService.owned(projectId, id, owner));
  }

  public Map<String, Object> get(UUID projectId, UUID id, String recordId, User owner) {
    MockResource resource = resourceService.owned(projectId, id, owner);
    return data.read(row(resource, recordId));
  }

  /** A new record, first in the list: generated from the fields, with the body's values on top. */
  @Transactional
  public Map<String, Object> create(UUID projectId, UUID id, Map<String, Object> body, User owner) {
    MockResource resource = resourceService.owned(projectId, id, owner);
    Project project = projectService.getOwnedProject(projectId, owner);
    if (data.count(resource) >= MockResource.MAX_RECORDS) {
      throw new BusinessRuleException(
          "A resource keeps at most " + MockResource.MAX_RECORDS + " records");
    }
    List<ResourceFieldDto> fields = data.fields(resource);
    Map<String, Object> record =
        new LinkedHashMap<>(
            generator
                .generate(fields, 1, project.getSettings().getDataLocale(), data.idsOf(projectId))
                .getFirst());
    record.put(resource.getIdField(), nextId(resource, fields));
    record.putAll(body);
    String key = checkedKey(resource, record);
    if (records.existsByResourceIdAndDatasetAndRecordKey(resource.getId(), MockRecord.REAL, key)) {
      throw new ConflictException("A record already has " + resource.getIdField() + " " + key);
    }
    data.addFirst(resource, record);
    touch(resource);
    return record;
  }

  /** Replaces a record with the body; without an id, it keeps its own. */
  @Transactional
  public Map<String, Object> replace(
      UUID projectId, UUID id, String recordId, Map<String, Object> body, User owner) {
    MockResource resource = resourceService.owned(projectId, id, owner);
    MockRecord row = row(resource, recordId);
    Map<String, Object> record = new LinkedHashMap<>(body);
    if (record.get(resource.getIdField()) == null) {
      record.put(resource.getIdField(), data.read(row).get(resource.getIdField()));
    }
    String key = checkedKey(resource, record);
    if (!key.equals(row.getRecordKey())
        && records.existsByResourceIdAndDatasetAndRecordKey(
            resource.getId(), MockRecord.REAL, key)) {
      throw new ConflictException("A record already has " + resource.getIdField() + " " + key);
    }
    data.update(resource, row, record);
    touch(resource);
    return record;
  }

  @Transactional
  public void delete(UUID projectId, UUID id, String recordId, User owner) {
    MockResource resource = resourceService.owned(projectId, id, owner);
    data.delete(resource, row(resource, recordId));
    touch(resource);
  }

  @Transactional
  public Changed<Void> deleteMany(UUID projectId, UUID id, Collection<?> ids, User owner) {
    MockResource resource = resourceService.owned(projectId, id, owner);
    Set<String> keys = ids.stream().map(ResourceData::keyOf).collect(Collectors.toSet());
    if (keys.isEmpty()) {
      return new Changed<>(null, null);
    }
    Optional<Snapshot> backup =
        snapshotService.autoSnapshot(projectId, SnapshotAction.DELETE_RECORDS, resource.getName());
    data.deleteByKeys(resource, keys);
    touch(resource);
    return Changed.of(null, backup);
  }

  @Transactional
  public Changed<ResourceDetailResponse> regenerate(
      UUID projectId, UUID id, int count, User owner) {
    MockResource resource = resourceService.owned(projectId, id, owner);
    Project project = projectService.getOwnedProject(projectId, owner);
    Optional<Snapshot> backup =
        snapshotService.autoSnapshot(projectId, SnapshotAction.REGENERATE, resource.getName());
    List<Map<String, Object>> fresh =
        generator.generate(
            data.fields(resource),
            count,
            project.getSettings().getDataLocale(),
            data.idsOf(projectId),
            resource.getIdField());
    data.replaceAll(resource, ResourceService.checkedList(resource, fresh));
    touch(resource);
    return Changed.of(resourceService.detail(resource), backup);
  }

  /** Every record at once, as the JSON view and an import send them. */
  @Transactional
  public Changed<ResourceDetailResponse> replaceAll(
      UUID projectId, UUID id, List<Map<String, Object>> list, User owner) {
    MockResource resource = resourceService.owned(projectId, id, owner);
    ResourceService.checkedList(resource, list);
    Optional<Snapshot> backup =
        snapshotService.autoSnapshot(projectId, SnapshotAction.IMPORT, resource.getName());
    data.replaceAll(resource, list);
    touch(resource);
    return Changed.of(resourceService.detail(resource), backup);
  }

  private MockRecord row(MockResource resource, String recordId) {
    return records
        .findByResourceIdAndDatasetAndRecordKey(resource.getId(), MockRecord.REAL, recordId)
        .orElseThrow(() -> ResourceNotFoundException.of("Record", recordId));
  }

  private String checkedKey(MockResource resource, Map<String, Object> record) {
    String key = ResourceData.keyOf(resource, record);
    if (key.isEmpty() || key.length() > 255) {
      throw new BusinessRuleException(
          "The record needs " + resource.getIdField() + ", of at most 255 characters");
    }
    return key;
  }

  /** An id nobody has: the next integer, or a new UUID. */
  Object nextId(MockResource resource, List<ResourceFieldDto> fields) {
    FieldType type =
        fields.stream()
            .filter(field -> field.name().equals(resource.getIdField()))
            .map(ResourceFieldDto::type)
            .findFirst()
            .orElse(FieldType.STRING);
    if (type != FieldType.INTEGER) {
      return UUID.randomUUID().toString();
    }
    return records.findKeys(resource.getId(), MockRecord.REAL).stream()
            .mapToLong(RecordService::asLong)
            .max()
            .orElse(0)
        + 1;
  }

  private static long asLong(String key) {
    try {
      return Long.parseLong(key);
    } catch (NumberFormatException e) {
      return 0;
    }
  }

  private void touch(MockResource resource) {
    resource.touch(clock.instant());
    resources.save(resource);
  }

  static String normalize(String text) {
    return Normalizer.normalize(text, Normalizer.Form.NFD)
        .replaceAll("\\p{M}", "")
        .toLowerCase(Locale.ROOT);
  }
}
