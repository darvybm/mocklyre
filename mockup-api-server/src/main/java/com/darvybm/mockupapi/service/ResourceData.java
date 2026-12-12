package com.darvybm.mockupapi.service;

import com.darvybm.mockupapi.config.ResourceProperties;
import com.darvybm.mockupapi.datagen.RecordGenerator.IdsOf;
import com.darvybm.mockupapi.dto.request.ResourceFieldDto;
import com.darvybm.mockupapi.exception.BusinessRuleException;
import com.darvybm.mockupapi.model.entity.MockRecord;
import com.darvybm.mockupapi.model.entity.MockResource;
import com.darvybm.mockupapi.repository.MockRecordRepository;
import com.darvybm.mockupapi.repository.MockResourceRepository;
import com.darvybm.mockupapi.stream.RecordChangedEvent;
import java.math.BigDecimal;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reads and writes what resources keep as JSON (fields and records) and the records themselves. A
 * record's key is the value of the resource's id field as text: "7" for 7, the string itself for a
 * string, so a record is found from the id in a URL.
 *
 * <p>A resource may keep many thousands of records, so nothing here loads them all: lists, filters,
 * sorting and searches run in the database, whole lists are read and written a chunk at a time, and
 * copies between datasets never leave it.
 */
@Component
@RequiredArgsConstructor
public class ResourceData {

  /** Records read or written at once when going through a whole list. */
  public static final int CHUNK = 1000;

  /** Most ids a generated reference picks from, spread over the whole list. */
  static final int MAX_IDS = 10_000;

  private static final TypeReference<List<ResourceFieldDto>> FIELDS = new TypeReference<>() {};
  private static final TypeReference<LinkedHashMap<String, Object>> RECORD =
      new TypeReference<>() {};

  /** Letters with accents and the plain ones they become, as {@link #normalize} leaves them. */
  private static final String ACCENTED;

  private static final String PLAIN;

  static {
    StringBuilder accented = new StringBuilder();
    StringBuilder plain = new StringBuilder();
    for (char letter = 'À'; letter <= 'ſ'; letter++) {
      String stripped =
          Normalizer.normalize(String.valueOf(letter), Normalizer.Form.NFD)
              .replaceAll("\\p{M}", "");
      if (stripped.length() == 1 && stripped.charAt(0) != letter) {
        accented.append(letter);
        plain.append(stripped);
      }
    }
    ACCENTED = accented.toString();
    PLAIN = plain.toString();
  }

  /** The text of a record as {@link #normalize} leaves it, kept next to it. */
  private static final String SEARCHABLE = "r.search";

  private static final String INSERT =
      "INSERT INTO resource_records"
          + " (id, resource_id, dataset, record_key, position, data, search)"
          + " VALUES (?, ?, ?, ?, ?, ?, ?)";

  private final JsonMapper jsonMapper;
  private final MockResourceRepository resources;
  private final MockRecordRepository records;
  private final NamedParameterJdbcTemplate jdbc;
  private final ResourceProperties properties;
  private final ApplicationEventPublisher events;

  public List<ResourceFieldDto> fields(MockResource resource) {
    return jsonMapper.readValue(resource.getFieldsJson(), FIELDS);
  }

  public String writeFields(List<ResourceFieldDto> fields) {
    return jsonMapper.writeValueAsString(fields);
  }

  public Map<String, Object> read(MockRecord record) {
    return read(record.getData());
  }

  /** A record from its stored JSON, its fields in the order they were written. */
  public Map<String, Object> read(String json) {
    return jsonMapper.readValue(json, RECORD);
  }

  public String write(Object value) {
    return jsonMapper.writeValueAsString(value);
  }

  public <T> T parse(String json, TypeReference<T> type) {
    return jsonMapper.readValue(json, type);
  }

  /** The letters with accents a search compares without them. */
  static String accented() {
    return ACCENTED;
  }

  /** The plain letters they become, one for each. */
  static String plain() {
    return PLAIN;
  }

  /** Records each resource keeps at most. */
  public int maxRecords() {
    return properties.maxRecords();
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

  /** Text as searches compare it: without accents and in lower case. */
  public static String normalize(String text) {
    return MockRecord.searchable(text);
  }

  // ---------------------------------------------------------------- counting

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

  // ---------------------------------------------------------------- reading

  /** A record of a dataset, by its key. */
  public Optional<MockRecord> row(MockResource resource, UUID dataset, String key) {
    return records.findByResourceIdAndDatasetAndRecordKey(resource.getId(), dataset, key);
  }

  public boolean exists(MockResource resource, UUID dataset, String key) {
    return records.existsByResourceIdAndDatasetAndRecordKey(resource.getId(), dataset, key);
  }

  /** The records of a dataset with these keys, by key; keys of no record are left out. */
  public Map<String, Map<String, Object>> byKeys(
      MockResource resource, UUID dataset, Collection<String> keys) {
    Map<String, Map<String, Object>> found = new HashMap<>();
    List<String> all = List.copyOf(new HashSet<>(keys));
    for (int from = 0; from < all.size(); from += CHUNK) {
      jdbc.query(
          "SELECT r.record_key, r.data FROM resource_records r"
              + " WHERE r.resource_id = :resource AND r.dataset = :dataset"
              + " AND r.record_key IN (:keys)",
          of(resource, dataset)
              .addValue("keys", all.subList(from, Math.min(from + CHUNK, all.size()))),
          row -> {
            found.put(row.getString(1), read(row.getString(2)));
          });
    }
    return found;
  }

  /** The first record of a dataset, if it has any. */
  public Optional<Map<String, Object>> first(MockResource resource, UUID dataset) {
    return jdbc
        .queryForList(
            "SELECT r.data FROM resource_records r"
                + " WHERE r.resource_id = :resource AND r.dataset = :dataset"
                + " ORDER BY r.position LIMIT 1",
            of(resource, dataset),
            String.class)
        .stream()
        .findFirst()
        .map(this::read);
  }

  /** A record of a dataset picked at random, if it has any. */
  public Optional<Map<String, Object>> any(MockResource resource, UUID dataset, Random random) {
    int count = count(resource, dataset);
    if (count == 0) {
      return Optional.empty();
    }
    return jdbc
        .queryForList(
            "SELECT r.data FROM resource_records r"
                + " WHERE r.resource_id = :resource AND r.dataset = :dataset"
                + " ORDER BY r.position OFFSET :skip LIMIT 1",
            of(resource, dataset).addValue("skip", random.nextInt(count)),
            String.class)
        .stream()
        .findFirst()
        .map(this::read);
  }

  /**
   * At most this many records of a dataset, spread evenly over the whole list in its order: all of
   * them when it has no more.
   */
  public List<Map<String, Object>> spread(MockResource resource, UUID dataset, int max) {
    int count = count(resource, dataset);
    if (count == 0 || max <= 0) {
      return List.of();
    }
    List<Map<String, Object>> found = new ArrayList<>(Math.min(count, max));
    jdbc.query(
        "SELECT s.data FROM (SELECT r.data, r.position,"
            + " row_number() OVER (ORDER BY r.position) AS n FROM resource_records r"
            + " WHERE r.resource_id = :resource AND r.dataset = :dataset) s"
            + " WHERE (s.n - 1) % :step = 0 ORDER BY s.position LIMIT :max",
        of(resource, dataset).addValue("step", step(count, max)).addValue("max", max),
        row -> {
          found.add(read(row.getString(1)));
        });
    return found;
  }

  /** The largest whole-number key of a dataset, or 0 when it has none. */
  public long largestKey(MockResource resource, UUID dataset) {
    Long largest =
        jdbc.queryForObject(
            "SELECT max(r.record_key::bigint) FROM resource_records r"
                + " WHERE r.resource_id = :resource AND r.dataset = :dataset"
                + " AND r.record_key ~ '^-?[0-9]{1,18}$'",
            of(resource, dataset),
            Long.class);
    return largest == null ? 0 : largest;
  }

  /**
   * Whether a record of the dataset other than the one with this key has the value in the field,
   * compared as keys are: numbers by value, text as it is.
   */
  public boolean anyOtherHas(
      MockResource resource, UUID dataset, String field, Object value, @Nullable String ownKey) {
    MapSqlParameterSource params =
        of(resource, dataset).addValue("field", field).addValue("text", keyOf(value));
    StringBuilder sql =
        new StringBuilder(
            "SELECT EXISTS (SELECT 1 FROM resource_records r"
                + " WHERE r.resource_id = :resource AND r.dataset = :dataset"
                + " AND (r.data::json ->> CAST(:field AS text) = :text");
    BigDecimal number = number(keyOf(value));
    if (number != null) {
      sql.append(" OR ").append(numberOf(":field")).append(" = :number");
      params.addValue("number", number);
    }
    sql.append(')');
    if (ownKey != null) {
      sql.append(" AND r.record_key <> :own");
      params.addValue("own", ownKey);
    }
    sql.append(')');
    return Boolean.TRUE.equals(jdbc.queryForObject(sql.toString(), params, Boolean.class));
  }

  /** How many records of a dataset the query keeps. */
  public int count(MockResource resource, UUID dataset, RecordQuery query) {
    MapSqlParameterSource params = of(resource, dataset);
    String where = where(query, params);
    Integer count =
        jdbc.queryForObject(
            "SELECT count(*) FROM resource_records r WHERE " + where, params, Integer.class);
    return count == null ? 0 : count;
  }

  /** A page of the records the query keeps, in its order. */
  public List<Map<String, Object>> page(
      MockResource resource, UUID dataset, RecordQuery query, long offset, int limit) {
    MapSqlParameterSource params = of(resource, dataset);
    String where = where(query, params);
    String order = orderBy(query, params);
    List<Map<String, Object>> page = new ArrayList<>(Math.min(limit, CHUNK));
    jdbc.query(
        "SELECT r.data FROM resource_records r WHERE "
            + where
            + " ORDER BY "
            + order
            + " OFFSET :offset LIMIT :limit",
        params.addValue("offset", offset).addValue("limit", limit),
        row -> {
          page.add(read(row.getString(1)));
        });
    return page;
  }

  /** Every record of a dataset, in order, a chunk at a time as stored JSON. */
  public void forEachText(MockResource resource, UUID dataset, Consumer<List<String>> chunk) {
    long after = Long.MIN_VALUE;
    while (true) {
      List<String> texts = new ArrayList<>(CHUNK);
      long[] last = {after};
      jdbc.query(
          "SELECT r.position, r.data FROM resource_records r"
              + " WHERE r.resource_id = :resource AND r.dataset = :dataset"
              + " AND r.position > :after ORDER BY r.position LIMIT :chunk",
          of(resource, dataset).addValue("after", after).addValue("chunk", CHUNK),
          row -> {
            last[0] = row.getLong(1);
            texts.add(row.getString(2));
          });
      if (texts.isEmpty()) {
        return;
      }
      chunk.accept(texts);
      if (texts.size() < CHUNK) {
        return;
      }
      after = last[0];
    }
  }

  /** Every record of a dataset, in order, a chunk at a time. */
  public void forEach(
      MockResource resource, UUID dataset, Consumer<List<Map<String, Object>>> chunk) {
    forEachText(
        resource,
        dataset,
        texts -> {
          List<Map<String, Object>> list = new ArrayList<>(texts.size());
          texts.forEach(text -> list.add(read(text)));
          chunk.accept(list);
        });
  }

  // ---------------------------------------------------------------- writing one record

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
  public void deleteByKeys(MockResource resource, Collection<String> keys) {
    List<String> all = List.copyOf(keys);
    for (int from = 0; from < all.size(); from += CHUNK) {
      records.deleteByKeys(
          resource.getId(), MockRecord.REAL, all.subList(from, Math.min(from + CHUNK, all.size())));
    }
    events.publishEvent(
        RecordChangedEvent.many(resource.getProjectId(), resource.getId(), MockRecord.REAL));
  }

  /** Deletes every record a scenario keeps apart. */
  public void deleteDataset(UUID dataset) {
    if (!MockRecord.REAL.equals(dataset)) {
      records.deleteDataset(dataset);
    }
  }

  // ---------------------------------------------------------------- writing whole lists

  /** Puts these records in place of all the resource's real ones, in this order. */
  public int replaceAll(MockResource resource, List<Map<String, Object>> list) {
    return replaceAll(resource, MockRecord.REAL, list.iterator());
  }

  /** Puts these records in place of all the resource's ones in a dataset, in this order. */
  public int replaceAll(MockResource resource, UUID dataset, List<Map<String, Object>> list) {
    return replaceAll(resource, dataset, list.iterator());
  }

  /**
   * Puts these records in place of all the resource's ones in a dataset, in this order, writing
   * them a chunk at a time as they come.
   *
   * @return how many records it keeps now
   * @throws BusinessRuleException when a record has no id, a repeated one, or there are too many
   */
  public int replaceAll(
      MockResource resource, UUID dataset, Iterator<Map<String, Object>> incoming) {
    records.deleteAllByResource(resource.getId(), dataset);
    Writer writer = new Writer(resource, dataset);
    incoming.forEachRemaining(writer::add);
    writer.flush();
    events.publishEvent(
        RecordChangedEvent.many(resource.getProjectId(), resource.getId(), dataset));
    return writer.count;
  }

  /**
   * Changes every real record with the function, in order, a chunk at a time. The new records are
   * written apart and take the place of the old ones once all are written.
   *
   * @return how many records it keeps
   */
  public int rewrite(MockResource resource, UnaryOperator<Map<String, Object>> change) {
    UUID staging = UUID.randomUUID();
    Writer writer = new Writer(resource, staging);
    forEach(
        resource,
        MockRecord.REAL,
        chunk -> chunk.forEach(record -> writer.add(change.apply(record))));
    writer.flush();
    records.deleteAllByResource(resource.getId(), MockRecord.REAL);
    jdbc.update(
        "UPDATE resource_records SET dataset = :real"
            + " WHERE resource_id = :resource AND dataset = :dataset",
        of(resource, staging).addValue("real", MockRecord.REAL));
    events.publishEvent(
        RecordChangedEvent.many(resource.getProjectId(), resource.getId(), MockRecord.REAL));
    return writer.count;
  }

  /**
   * Copies the records of one dataset to another, in order, without leaving the database: all of
   * them, or the first ones up to the limit.
   *
   * @return how many it copied
   */
  public int copy(MockResource resource, UUID from, UUID to, @Nullable Integer limit) {
    records.deleteAllByResource(resource.getId(), to);
    int copied =
        jdbc.update(
            "INSERT INTO resource_records"
                + " (id, resource_id, dataset, record_key, position, data, search)"
                + " SELECT gen_random_uuid(), r.resource_id, :to, r.record_key, r.position, r.data,"
                + " r.search"
                + " FROM resource_records r"
                + " WHERE r.resource_id = :resource AND r.dataset = :dataset"
                + " ORDER BY r.position"
                + (limit == null ? "" : " LIMIT :limit"),
            of(resource, from).addValue("to", to).addValue("limit", limit));
    events.publishEvent(RecordChangedEvent.many(resource.getProjectId(), resource.getId(), to));
    return copied;
  }

  /**
   * Writes the records of one dataset, changed by the function, to another, in order, a chunk at a
   * time.
   *
   * @return how many it wrote
   */
  public int copy(
      MockResource resource, UUID from, UUID to, UnaryOperator<Map<String, Object>> change) {
    records.deleteAllByResource(resource.getId(), to);
    Writer writer = new Writer(resource, to);
    forEach(resource, from, chunk -> chunk.forEach(record -> writer.add(change.apply(record))));
    writer.flush();
    events.publishEvent(RecordChangedEvent.many(resource.getProjectId(), resource.getId(), to));
    return writer.count;
  }

  /**
   * Writes records in order, a chunk at a time, refusing a record without an id, a repeated id or
   * one past the limit. Only the keys written so far are kept, to tell repeated ones.
   */
  private final class Writer {

    private final MockResource resource;
    private final UUID dataset;
    private final Set<String> keys = new HashSet<>();
    private final List<Object[]> pending = new ArrayList<>(CHUNK);
    private int count;

    Writer(MockResource resource, UUID dataset) {
      this.resource = resource;
      this.dataset = dataset;
    }

    void add(Map<String, Object> record) {
      if (count >= properties.maxRecords()) {
        throw tooMany(properties.maxRecords());
      }
      String key = checkedKey(resource, record);
      if (!keys.add(key)) {
        throw new BusinessRuleException(
            resource.getIdField() + " must not repeat: " + key + " is in two records");
      }
      count++;
      String json = write(record);
      pending.add(
          new Object[] {
            UUID.randomUUID(),
            resource.getId(),
            dataset,
            key,
            (long) count,
            json,
            MockRecord.searchable(json)
          });
      if (pending.size() >= CHUNK) {
        flush();
      }
    }

    void flush() {
      if (pending.isEmpty()) {
        return;
      }
      jdbc.getJdbcTemplate().batchUpdate(INSERT, pending);
      pending.clear();
    }
  }

  /**
   * Records with an id each, none repeated and not too many: what a list of records must be.
   *
   * @throws BusinessRuleException otherwise
   */
  public List<Map<String, Object>> checked(MockResource resource, List<Map<String, Object>> list) {
    if (list.size() > properties.maxRecords()) {
      throw tooMany(properties.maxRecords());
    }
    Set<String> keys = new HashSet<>();
    for (Map<String, Object> record : list) {
      String key = checkedKey(resource, record);
      if (!keys.add(key)) {
        throw new BusinessRuleException(
            resource.getIdField() + " must not repeat: " + key + " is in two records");
      }
    }
    return list;
  }

  /** The refusal for one record too many. */
  public static BusinessRuleException tooMany(int max) {
    return new BusinessRuleException("A resource keeps at most " + max + " records");
  }

  private static String checkedKey(MockResource resource, Map<String, Object> record) {
    String key = keyOf(resource, record);
    if (key.isEmpty()) {
      throw new BusinessRuleException("Every record needs " + resource.getIdField());
    }
    if (key.length() > 255) {
      throw new BusinessRuleException(resource.getIdField() + " is too long in a record");
    }
    return key;
  }

  // ---------------------------------------------------------------- references

  /** The ids of the project's resource at a base path, for fields that point to it. */
  public IdsOf idsOf(UUID projectId) {
    return idsOf(projectId, MockRecord.REAL);
  }

  /**
   * The same, among the records of a dataset: all of them, or as many as {@link #MAX_IDS} spread
   * over the whole list when it has more.
   */
  public IdsOf idsOf(UUID projectId, UUID dataset) {
    Map<String, List<Object>> cache = new HashMap<>();
    return path ->
        cache.computeIfAbsent(
            path,
            key ->
                resources
                    .findByProjectIdAndBasePath(projectId, key)
                    .map(target -> ids(target, dataset))
                    .orElse(List.of()));
  }

  private List<Object> ids(MockResource resource, UUID dataset) {
    int count = count(resource, dataset);
    if (count == 0) {
      return List.of();
    }
    List<Object> ids = new ArrayList<>(Math.min(count, MAX_IDS));
    jdbc.query(
        "SELECT s.id FROM (SELECT (r.data::json -> CAST(:field AS text))::text AS id, r.position,"
            + " row_number() OVER (ORDER BY r.position) AS n FROM resource_records r"
            + " WHERE r.resource_id = :resource AND r.dataset = :dataset) s"
            + " WHERE (s.n - 1) % :step = 0 AND s.id IS NOT NULL AND s.id <> 'null'"
            + " ORDER BY s.position LIMIT :max",
        of(resource, dataset)
            .addValue("field", resource.getIdField())
            .addValue("step", step(count, MAX_IDS))
            .addValue("max", MAX_IDS),
        row -> {
          ids.add(jsonMapper.readValue(row.getString(1), Object.class));
        });
    return ids;
  }

  // ---------------------------------------------------------------- SQL

  private static MapSqlParameterSource of(MockResource resource, UUID dataset) {
    return new MapSqlParameterSource()
        .addValue("resource", resource.getId())
        .addValue("dataset", dataset);
  }

  private static int step(int count, int max) {
    return Math.max(1, (count + max - 1) / max);
  }

  private static @Nullable BigDecimal number(String text) {
    if (text.isBlank()) {
      return null;
    }
    try {
      return new BigDecimal(text.strip());
    } catch (NumberFormatException e) {
      return null;
    }
  }

  /** A field's value as a number in SQL, or null when it is not one. */
  private static String numberOf(String field) {
    return "(CASE WHEN json_typeof(r.data::json -> CAST("
        + field
        + " AS text)) = 'number' THEN (r.data::json ->> CAST("
        + field
        + " AS text))::numeric END)";
  }

  private static String where(RecordQuery query, MapSqlParameterSource params) {
    StringBuilder where = new StringBuilder("r.resource_id = :resource AND r.dataset = :dataset");
    if (query.text() != null && !query.text().isEmpty()) {
      where.append(" AND strpos(").append(SEARCHABLE).append(", :text) > 0");
      params.addValue("text", query.text());
    }
    int index = 0;
    for (RecordQuery.Filter filter : query.filters()) {
      if (filter.key() && filter.values().stream().noneMatch(String::isEmpty)) {
        Set<String> keys = new HashSet<>();
        for (String value : filter.values()) {
          keys.add(value);
          BigDecimal number = number(value);
          if (number != null) {
            keys.add(keyOf(number));
          }
        }
        where.append(" AND r.record_key IN (:keys").append(index).append(')');
        params.addValue("keys" + index, keys);
        index++;
        continue;
      }
      String field = ":filter" + index;
      params.addValue("filter" + index, filter.field());
      List<String> texts = new ArrayList<>();
      List<BigDecimal> numbers = new ArrayList<>();
      boolean empty = false;
      for (String value : filter.values()) {
        texts.add(value.toLowerCase(Locale.ROOT));
        BigDecimal number = number(value);
        if (number != null) {
          numbers.add(number);
        }
        empty |= value.isEmpty();
      }
      where
          .append(" AND (lower(r.data::json ->> CAST(")
          .append(field)
          .append(" AS text)) IN (:texts");
      where.append(index).append(')');
      params.addValue("texts" + index, texts);
      if (!numbers.isEmpty()) {
        where.append(" OR ").append(numberOf(field)).append(" IN (:numbers").append(index);
        where.append(')');
        params.addValue("numbers" + index, numbers);
      }
      if (empty) {
        where.append(" OR coalesce(json_typeof(r.data::json -> CAST(").append(field);
        where.append(" AS text)), 'null') = 'null'");
      }
      where.append(')');
      index++;
    }
    return where.toString();
  }

  private static String orderBy(RecordQuery query, MapSqlParameterSource params) {
    List<String> parts = new ArrayList<>();
    if (query.keyFirst() && query.text() != null && !query.text().isEmpty()) {
      // Ids are compared in lower case only: translating accents in SQL is slow on long lists.
      parts.add("(lower(r.record_key) = :text) DESC");
    }
    int index = 0;
    for (RecordQuery.Sort sort : query.sorts()) {
      String field = ":sort" + index;
      params.addValue("sort" + index, sort.field());
      String value =
          switch (sort.type()) {
            case INTEGER, NUMBER -> numberOf(field);
            case BOOLEAN ->
                "(CASE WHEN json_typeof(r.data::json -> CAST("
                    + field
                    + " AS text)) = 'boolean' THEN (r.data::json ->> CAST("
                    + field
                    + " AS text))::boolean END)";
            default -> "lower(r.data::json ->> CAST(" + field + " AS text)) COLLATE \"C\"";
          };
      // Ascending puts empty values last and descending first, as reversing the order does.
      parts.add(value + (sort.descending() ? " DESC NULLS FIRST" : " ASC NULLS LAST"));
      index++;
    }
    parts.add("r.position");
    return String.join(", ", parts);
  }

  /** Tells the streams and webhooks of the resource what happened to one of its records. */
  private void changed(MockResource resource, UUID dataset, String op, Map<String, Object> record) {
    events.publishEvent(
        new RecordChangedEvent(resource.getProjectId(), resource.getId(), dataset, op, record));
  }
}
