package com.darvybm.mockupapi.service;

import com.darvybm.mockupapi.datagen.RecordGenerator.IdsOf;
import com.darvybm.mockupapi.dto.request.ResourceFieldDto;
import com.darvybm.mockupapi.model.entity.MockRecord;
import com.darvybm.mockupapi.model.entity.MockResource;
import com.darvybm.mockupapi.repository.MockRecordRepository;
import com.darvybm.mockupapi.repository.MockResourceRepository;
import com.darvybm.mockupapi.stream.RecordChangedEvent;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reads and writes what resources keep as JSON (fields and records) and the records themselves. A
 * record's key is the value of the resource's id field as text: "7" for 7, the string itself for a
 * string, so a record is found from the id in a URL.
 */
@Component
@RequiredArgsConstructor
public class ResourceData {

  private static final TypeReference<List<ResourceFieldDto>> FIELDS = new TypeReference<>() {};
  private static final TypeReference<LinkedHashMap<String, Object>> RECORD =
      new TypeReference<>() {};

  private final JsonMapper jsonMapper;
  private final MockResourceRepository resources;
  private final MockRecordRepository records;
  private final ApplicationEventPublisher events;

  public List<ResourceFieldDto> fields(MockResource resource) {
    return jsonMapper.readValue(resource.getFieldsJson(), FIELDS);
  }

  public String writeFields(List<ResourceFieldDto> fields) {
    return jsonMapper.writeValueAsString(fields);
  }

  public Map<String, Object> read(MockRecord record) {
    return jsonMapper.readValue(record.getData(), RECORD);
  }

  public String write(Object value) {
    return jsonMapper.writeValueAsString(value);
  }

  public <T> T parse(String json, TypeReference<T> type) {
    return jsonMapper.readValue(json, type);
  }

  /** The key of an id value: numbers without a needless ".0", text as it is. */
  public static String keyOf(@Nullable Object value) {
    return switch (value) {
      case null -> "";
      case String text -> text;
      case Double number when number == Math.rint(number) && !number.isInfinite() ->
          String.valueOf(number.longValue());
      case Float number when number == Math.rint(number) && !number.isInfinite() ->
          String.valueOf(number.longValue());
      case BigDecimal number -> number.stripTrailingZeros().toPlainString();
      case Number number -> number.toString();
      case Boolean flag -> flag.toString();
      default -> String.valueOf(value);
    };
  }

  public static String keyOf(MockResource resource, Map<String, Object> record) {
    return keyOf(record.get(resource.getIdField()));
  }

  /** The real records of a resource, in order. */
  public List<Map<String, Object>> records(MockResource resource) {
    return records(resource, MockRecord.REAL);
  }

  /** The records of a resource in a dataset, in order. */
  public List<Map<String, Object>> records(MockResource resource, UUID dataset) {
    List<Map<String, Object>> list = new ArrayList<>();
    for (MockRecord record :
        records.findAllByResourceIdAndDatasetOrderByPositionAsc(resource.getId(), dataset)) {
      list.add(read(record));
    }
    return list;
  }

  public int count(MockResource resource) {
    return count(resource, MockRecord.REAL);
  }

  public int count(MockResource resource, UUID dataset) {
    return Math.toIntExact(records.countByResourceIdAndDataset(resource.getId(), dataset));
  }

  /** Real record counts of several resources at once. */
  public Map<UUID, Integer> counts(List<MockResource> list) {
    Map<UUID, Integer> counts = new HashMap<>();
    if (list.isEmpty()) {
      return counts;
    }
    for (Object[] row :
        records.countByResourceIds(
            list.stream().map(MockResource::getId).toList(), MockRecord.REAL)) {
      counts.put((UUID) row[0], ((Number) row[1]).intValue());
    }
    return counts;
  }

  /** A record of a dataset, by its key. */
  public Optional<MockRecord> row(MockResource resource, UUID dataset, String key) {
    return records.findByResourceIdAndDatasetAndRecordKey(resource.getId(), dataset, key);
  }

  public boolean exists(MockResource resource, UUID dataset, String key) {
    return records.existsByResourceIdAndDatasetAndRecordKey(resource.getId(), dataset, key);
  }

  public List<String> keys(MockResource resource, UUID dataset) {
    return records.findKeys(resource.getId(), dataset);
  }

  /** Puts these records in place of all the resource's real ones, in this order. */
  public void replaceAll(MockResource resource, List<Map<String, Object>> list) {
    replaceAll(resource, MockRecord.REAL, list);
  }

  /** Puts these records in place of all the resource's ones in a dataset, in this order. */
  public void replaceAll(MockResource resource, UUID dataset, List<Map<String, Object>> list) {
    records.deleteAllByResource(resource.getId(), dataset);
    List<MockRecord> rows = new ArrayList<>(list.size());
    long position = 0;
    for (Map<String, Object> record : list) {
      rows.add(
          new MockRecord(
              resource.getId(), dataset, keyOf(resource, record), ++position, write(record)));
    }
    records.saveAll(rows);
    records.flush();
    events.publishEvent(
        RecordChangedEvent.many(resource.getProjectId(), resource.getId(), dataset));
  }

  /** Adds a real record before all others. */
  public void addFirst(MockResource resource, Map<String, Object> record) {
    long position = records.findFirstPosition(resource.getId(), MockRecord.REAL).orElse(1L) - 1;
    records.saveAndFlush(
        new MockRecord(
            resource.getId(), MockRecord.REAL, keyOf(resource, record), position, write(record)));
    changed(resource, MockRecord.REAL, "created", record);
  }

  /** Adds a real record after all others. */
  public void addLast(MockResource resource, Map<String, Object> record) {
    addLast(resource, MockRecord.REAL, record);
  }

  /** Adds a record of a dataset after all others. */
  public void addLast(MockResource resource, UUID dataset, Map<String, Object> record) {
    long position = records.findLastPosition(resource.getId(), dataset).orElse(0L) + 1;
    records.saveAndFlush(
        new MockRecord(
            resource.getId(), dataset, keyOf(resource, record), position, write(record)));
    changed(resource, dataset, "created", record);
  }

  /** Changes a record in place; its key follows its id. */
  public void update(MockResource resource, MockRecord row, Map<String, Object> record) {
    row.setRecordKey(keyOf(resource, record));
    row.setData(write(record));
    records.saveAndFlush(row);
    changed(resource, row.getDataset(), "updated", record);
  }

  /** Deletes a record. */
  public void delete(MockResource resource, MockRecord row) {
    Map<String, Object> record = read(row);
    records.delete(row);
    changed(resource, row.getDataset(), "deleted", record);
  }

  /** Deletes the real records with these keys. */
  public void deleteByKeys(MockResource resource, java.util.Collection<String> keys) {
    records.deleteByKeys(resource.getId(), MockRecord.REAL, keys);
    events.publishEvent(
        RecordChangedEvent.many(resource.getProjectId(), resource.getId(), MockRecord.REAL));
  }

  /** Deletes every record a scenario keeps apart. */
  public void deleteDataset(UUID dataset) {
    if (!MockRecord.REAL.equals(dataset)) {
      records.deleteDataset(dataset);
    }
  }

  /** Tells the streams and webhooks of the resource what happened to one of its records. */
  private void changed(MockResource resource, UUID dataset, String op, Map<String, Object> record) {
    events.publishEvent(
        new RecordChangedEvent(resource.getProjectId(), resource.getId(), dataset, op, record));
  }

  /** The ids of the project's resource at a base path, for fields that point to it. */
  public IdsOf idsOf(UUID projectId) {
    return idsOf(projectId, MockRecord.REAL);
  }

  /** The same, among the records of a dataset. */
  public IdsOf idsOf(UUID projectId, UUID dataset) {
    Map<String, List<Object>> cache = new HashMap<>();
    return path ->
        cache.computeIfAbsent(
            path,
            key ->
                resources
                    .findByProjectIdAndBasePath(projectId, key)
                    .map(target ->
                        records(target, dataset).stream()
                            .map(record -> record.get(target.getIdField()))
                            .filter(id -> id != null)
                            .toList())
                    .orElse(List.of()));
  }
}
