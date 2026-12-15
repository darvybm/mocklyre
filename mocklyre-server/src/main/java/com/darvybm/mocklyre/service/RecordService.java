package com.darvybm.mocklyre.service;

import com.darvybm.mocklyre.datagen.RecordGenerator;
import com.darvybm.mocklyre.dto.request.ResourceFieldDto;
import com.darvybm.mocklyre.dto.response.PageResponse;
import com.darvybm.mocklyre.dto.response.ResourceDetailResponse;
import com.darvybm.mocklyre.exception.BusinessRuleException;
import com.darvybm.mocklyre.exception.ConflictException;
import com.darvybm.mocklyre.exception.ResourceNotFoundException;
import com.darvybm.mocklyre.model.entity.MockRecord;
import com.darvybm.mocklyre.model.entity.MockResource;
import com.darvybm.mocklyre.model.entity.Project;
import com.darvybm.mocklyre.model.entity.Snapshot;
import com.darvybm.mocklyre.model.entity.User;
import com.darvybm.mocklyre.model.enums.FieldType;
import com.darvybm.mocklyre.model.enums.ImportMode;
import com.darvybm.mocklyre.model.enums.SnapshotAction;
import com.darvybm.mocklyre.repository.MockResourceRepository;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.Collection;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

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
  private final ResourceData data;
  private final RecordGenerator generator;
  private final Clock clock;
  private final JsonMapper jsonMapper;

  /**
   * A page of records, optionally only those whose values contain the text. A record whose id is
   * exactly the text comes first, so a related record can be found by its id.
   */
  public PageResponse<Map<String, Object>> list(
      UUID projectId, UUID id, int page, int size, @Nullable String query, User owner) {
    MockResource resource = resourceService.owned(projectId, id, owner);
    String term = query == null ? "" : ResourceData.normalize(query.strip());
    RecordQuery select = new RecordQuery(term.isEmpty() ? null : term, List.of(), List.of(), true);
    int pageSize = Math.clamp(size, 1, MAX_LIST_SIZE);
    int pageNumber = Math.max(0, page);
    int total = data.count(resource, MockRecord.REAL, select);
    List<Map<String, Object>> content =
        data.page(resource, MockRecord.REAL, select, (long) pageNumber * pageSize, pageSize);
    return new PageResponse<>(
        content, pageNumber, pageSize, total, (total + pageSize - 1) / pageSize);
  }

  /**
   * Writes every record as a JSON array, a chunk at a time as they are stored, so a long list is
   * never held at once.
   */
  public void export(UUID projectId, UUID id, User owner, OutputStream out) throws IOException {
    MockResource resource = resourceService.owned(projectId, id, owner);
    Writer writer = new OutputStreamWriter(out, StandardCharsets.UTF_8);
    writer.write('[');
    boolean[] first = {true};
    try {
      data.forEachText(
          resource,
          MockRecord.REAL,
          texts -> {
            try {
              for (String text : texts) {
                if (!first[0]) {
                  writer.write(',');
                }
                first[0] = false;
                writer.write(text);
              }
              writer.flush();
            } catch (IOException e) {
              throw new UncheckedIOException(e);
            }
          });
    } catch (UncheckedIOException e) {
      throw e.getCause();
    }
    writer.write(']');
    writer.flush();
  }

  public Map<String, Object> get(UUID projectId, UUID id, String recordId, User owner) {
    MockResource resource = resourceService.owned(projectId, id, owner);
    return data.read(row(resource, recordId));
  }

  /** The generated values a new record would start with, without its id; nothing is saved. */
  public Map<String, Object> draft(UUID projectId, UUID id, User owner) {
    MockResource resource = resourceService.owned(projectId, id, owner);
    Project project = projectService.getOwnedProject(projectId, owner);
    Map<String, Object> record = generated(resource, project);
    record.remove(resource.getIdField());
    return record;
  }

  private Map<String, Object> generated(MockResource resource, Project project) {
    return new LinkedHashMap<>(
        generator
            .generate(
                data.fields(resource),
                1,
                project.getSettings().getDataLocale(),
                data.idsOf(project.getId()))
            .getFirst());
  }

  /** A new record, first in the list: generated from the fields, with the body's values on top. */
  @Transactional
  public Map<String, Object> create(UUID projectId, UUID id, Map<String, Object> body, User owner) {
    MockResource resource = resourceService.ownedToChangeOne(projectId, id, owner);
    Project project = projectService.getOwnedProject(projectId, owner);
    if (data.isFull(resource, MockRecord.REAL)) {
      throw ResourceData.tooMany(data.maxRecords());
    }
    Map<String, Object> record = generated(resource, project);
    record.put(resource.getIdField(), nextId(resource, data.fields(resource)));
    record.putAll(body);
    String key = checkedKey(resource, record);
    if (data.exists(resource, MockRecord.REAL, key)) {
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
    MockResource resource = resourceService.ownedToChangeOne(projectId, id, owner);
    MockRecord row = rowToChange(resource, recordId);
    Map<String, Object> record = new LinkedHashMap<>(body);
    if (record.get(resource.getIdField()) == null) {
      record.put(resource.getIdField(), data.read(row).get(resource.getIdField()));
    }
    String key = checkedKey(resource, record);
    if (!key.equals(row.getRecordKey()) && data.exists(resource, MockRecord.REAL, key)) {
      throw new ConflictException("A record already has " + resource.getIdField() + " " + key);
    }
    data.update(resource, row, record);
    touch(resource);
    return record;
  }

  @Transactional
  public void delete(UUID projectId, UUID id, String recordId, User owner) {
    MockResource resource = resourceService.ownedToChangeOne(projectId, id, owner);
    data.delete(resource, rowToChange(resource, recordId));
    touch(resource);
  }

  @Transactional
  public Changed<Void> deleteMany(UUID projectId, UUID id, Collection<?> ids, User owner) {
    MockResource resource = resourceService.ownedToChangeOne(projectId, id, owner);
    Set<String> keys = ids.stream().map(ResourceData::keyOf).collect(Collectors.toSet());
    if (keys.isEmpty()) {
      return new Changed<>(null, null);
    }
    // Kept for undo: the rows move to a dataset of their own instead of being deleted, which costs
    // the same; without automatic snapshots they are deleted for good.
    SnapshotService.Backup backup =
        snapshotService.backup(projectId, SnapshotAction.DELETE_RECORDS, resource.getName());
    if (backup.keeps()) {
      backup.keep(resource, data.takeOut(resource, keys), true);
    } else {
      data.deleteByKeys(resource, keys);
    }
    touch(resource);
    return Changed.of(null, backup.finish());
  }

  @Transactional
  public Changed<ResourceDetailResponse> regenerate(
      UUID projectId, UUID id, int count, User owner) {
    MockResource resource = resourceService.owned(projectId, id, owner);
    Project project = projectService.getOwnedProject(projectId, owner);
    if (count > data.maxRecords()) {
      throw new BusinessRuleException("count must be between 0 and " + data.maxRecords());
    }
    RecordGenerator.Batch batch =
        generator.batch(
            data.fields(resource),
            project.getSettings().getDataLocale(),
            data.idsOf(projectId),
            resource.getIdField(),
            count);
    // The records stream from the generator to the database as they are made; the old list is
    // kept as the automatic snapshot without copying it (see ResourceData#replace).
    ResourceData.Replaced replaced =
        data.replace(
            resource, MockRecord.REAL, Stream.generate(batch::next).limit(count).iterator());
    return kept(projectId, resource, SnapshotAction.REGENERATE, replaced);
  }

  /** Every record at once, as the JSON view and an import send them. */
  @Transactional
  public Changed<ResourceDetailResponse> replaceAll(
      UUID projectId, UUID id, List<Map<String, Object>> list, User owner) {
    MockResource resource = resourceService.owned(projectId, id, owner);
    ResourceData.Replaced replaced = data.replace(resource, MockRecord.REAL, list.iterator());
    return kept(projectId, resource, SnapshotAction.IMPORT, replaced);
  }

  /**
   * Imports records from a file as it arrives: a JSON array of objects (or one object), read one
   * record at a time and streamed to the database, so neither the file nor the list is ever held
   * whole. Replacing keeps the old list as the automatic snapshot; adding puts the records after
   * the current ones and refuses keys already there. Any error undoes the whole import.
   */
  @Transactional
  public Changed<ResourceDetailResponse> importStream(
      UUID projectId, UUID id, ImportMode mode, InputStream body, User owner) {
    try (RecordStream stream = RecordStream.open(jsonMapper, body)) {
      return importRecords(projectId, id, mode, stream, owner);
    }
  }

  /** The same from records already read, one at a time, such as a document's. */
  @Transactional
  public Changed<ResourceDetailResponse> importRecords(
      UUID projectId,
      UUID id,
      ImportMode mode,
      Iterator<Map<String, Object>> incoming,
      User owner) {
    if (mode == ImportMode.APPEND) {
      MockResource resource = resourceService.ownedToChangeAll(projectId, id, owner);
      data.append(resource, incoming);
      touch(resource);
      return new Changed<>(resourceService.detail(resource), null);
    }
    MockResource resource = resourceService.owned(projectId, id, owner);
    ResourceData.Replaced replaced = data.replace(resource, MockRecord.REAL, incoming);
    return kept(projectId, resource, SnapshotAction.IMPORT, replaced);
  }

  /** Keeps the list a replace left as the action's automatic snapshot, and answers. */
  private Changed<ResourceDetailResponse> kept(
      UUID projectId,
      MockResource resource,
      SnapshotAction action,
      ResourceData.Replaced replaced) {
    SnapshotService.Backup backup = snapshotService.backup(projectId, action, resource.getName());
    UUID released = Objects.requireNonNull(replaced.released());
    if (data.isEmpty(resource, released)) {
      // Nothing to undo (a new resource, an empty list): no snapshot for it.
      data.trash(resource, released);
    } else {
      backup.keep(resource, released, false);
    }
    touch(resource);
    return Changed.of(resourceService.detail(resource), backup.finish());
  }

  private MockRecord row(MockResource resource, String recordId) {
    // Through ResourceData, which turns REAL into the resource's live dataset.
    return data.row(resource, MockRecord.REAL, recordId)
        .orElseThrow(() -> ResourceNotFoundException.of("Record", recordId));
  }

  private MockRecord rowToChange(MockResource resource, String recordId) {
    return data.rowToChange(resource, MockRecord.REAL, recordId)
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
    return data.nextKey(resource, MockRecord.REAL);
  }

  private void touch(MockResource resource) {
    resource.touch(clock.instant());
    resources.save(resource);
  }
}
