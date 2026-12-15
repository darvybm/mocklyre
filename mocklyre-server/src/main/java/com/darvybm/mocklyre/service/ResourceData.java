package com.darvybm.mocklyre.service;

import com.darvybm.mocklyre.config.ResourceProperties;
import com.darvybm.mocklyre.datagen.RecordGenerator.IdsOf;
import com.darvybm.mocklyre.dto.request.ResourceFieldDto;
import com.darvybm.mocklyre.exception.BusinessRuleException;
import com.darvybm.mocklyre.model.entity.MockRecord;
import com.darvybm.mocklyre.model.entity.MockResource;
import com.darvybm.mocklyre.repository.MockRecordRepository;
import com.darvybm.mocklyre.repository.MockResourceRepository;
import com.darvybm.mocklyre.stream.RecordChangedEvent;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Savepoint;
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
import java.util.Objects;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;
import javax.sql.DataSource;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.postgresql.PGConnection;
import org.postgresql.copy.CopyIn;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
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

  /** Most decimals, or zeros at the end, a number may have to be looked for as one. */
  private static final int MAX_DIGITS = 1_000;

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

  private final JsonMapper jsonMapper;
  private final MockResourceRepository resources;
  private final MockRecordRepository records;
  private final NamedParameterJdbcTemplate jdbc;
  private final ResourceProperties properties;
  private final RecordNumbers numbers;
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
    return Math.toIntExact(
        records.countByResourceIdAndDataset(resource.getId(), stored(resource, dataset)));
  }

  /** Whether a stored dataset of the resource has no records, without counting them. */
  public boolean isEmpty(MockResource resource, UUID dataset) {
    return !Boolean.TRUE.equals(
        jdbc.queryForObject(
            "SELECT EXISTS (SELECT 1 FROM resource_records r"
                + " WHERE r.resource_id = :resource AND r.dataset = :dataset)",
            of(resource, dataset),
            Boolean.class));
  }

  /**
   * Whether a dataset has as many records as a resource keeps. Records are numbered as they are
   * added, so while the first and the last are not that far apart it cannot be full; only then are
   * they counted, which takes going through them all.
   */
  public boolean isFull(MockResource resource, UUID dataset) {
    Long span =
        jdbc.queryForObject(
            "SELECT max(r.position) - min(r.position) + 1 FROM resource_records r"
                + " WHERE r.resource_id = :resource AND r.dataset = :dataset",
            of(resource, dataset),
            Long.class);
    return span != null && span >= maxRecords() && count(resource, dataset) >= maxRecords();
  }

  /** Real record counts of several resources at once. */
  public Map<UUID, Integer> counts(List<MockResource> list) {
    Map<UUID, Integer> counts = new HashMap<>();
    if (list.isEmpty()) {
      return counts;
    }
    // Each resource counts the rows of its own live dataset.
    jdbc.query(
        "SELECT r.resource_id, count(*) FROM resource_records r"
            + " JOIN resources s ON s.id = r.resource_id AND r.dataset = s.live_dataset"
            + " WHERE r.resource_id IN (:ids) GROUP BY r.resource_id",
        new MapSqlParameterSource("ids", list.stream().map(MockResource::getId).toList()),
        row -> {
          counts.put(row.getObject(1, UUID.class), row.getInt(2));
        });
    return counts;
  }

  // ---------------------------------------------------------------- reading

  /** A record of a dataset, by its key. */
  public Optional<MockRecord> row(MockResource resource, UUID dataset, String key) {
    return records.findByResourceIdAndDatasetAndRecordKey(
        resource.getId(), stored(resource, dataset), key);
  }

  /** The same, to change it: nobody else does until the transaction ends. */
  public Optional<MockRecord> rowToChange(MockResource resource, UUID dataset, String key) {
    return records.findLockedByResourceIdAndDatasetAndRecordKey(
        resource.getId(), stored(resource, dataset), key);
  }

  public boolean exists(MockResource resource, UUID dataset, String key) {
    return records.existsByResourceIdAndDatasetAndRecordKey(
        resource.getId(), stored(resource, dataset), key);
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

  /**
   * The first real record of each of these resources, by resource; those with none are left out.
   */
  public Map<UUID, Map<String, Object>> firsts(List<MockResource> list) {
    Map<UUID, Map<String, Object>> firsts = new HashMap<>();
    if (list.isEmpty()) {
      return firsts;
    }
    jdbc.query(
        "SELECT s.id, first.data FROM resources s CROSS JOIN LATERAL"
            + " (SELECT r.data FROM resource_records r"
            + " WHERE r.resource_id = s.id AND r.dataset = s.live_dataset"
            + " ORDER BY r.position LIMIT 1) AS first WHERE s.id IN (:ids)",
        new MapSqlParameterSource("ids", list.stream().map(MockResource::getId).toList()),
        row -> {
          firsts.put(row.getObject(1, UUID.class), read(row.getString(2)));
        });
    return firsts;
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

  /** The whole-number key after the largest of a dataset, given to nobody else. */
  public long nextKey(MockResource resource, UUID dataset) {
    return numbers.nextKey(stored(resource, dataset), () -> largestKey(resource, dataset));
  }

  /**
   * The largest whole-number key of a dataset, or 0 when it has none. The index
   * ix_resource_records_number has this same condition.
   */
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
    MapSqlParameterSource params = of(resource, dataset).addValue("field", field);
    StringBuilder sql =
        new StringBuilder(
            "SELECT EXISTS (SELECT 1 FROM resource_records r"
                + " WHERE r.resource_id = :resource AND r.dataset = :dataset AND ");
    sql.append(isOneOf("field", sameAs(keyOf(value)), params));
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
    UUID live = resource.getLiveDataset();
    long position = records.findFirstPosition(resource.getId(), live).orElse(1L) - 1;
    records.saveAndFlush(
        new MockRecord(resource.getId(), live, keyOf(resource, record), position, write(record)));
    changed(resource, MockRecord.REAL, "created", record);
  }

  /** Adds a real record after all others. */
  public void addLast(MockResource resource, Map<String, Object> record) {
    addLast(resource, MockRecord.REAL, record);
  }

  /** Adds a record of a dataset after all others. */
  public void addLast(MockResource resource, UUID dataset, Map<String, Object> record) {
    UUID target = stored(resource, dataset);
    long position =
        numbers.nextPosition(
            target, () -> records.findLastPosition(resource.getId(), target).orElse(0L));
    records.saveAndFlush(
        new MockRecord(resource.getId(), target, keyOf(resource, record), position, write(record)));
    changed(resource, dataset, "created", record);
  }

  /** Changes a record in place; its key follows its id. */
  public void update(MockResource resource, MockRecord row, Map<String, Object> record) {
    row.setRecordKey(keyOf(resource, record));
    row.setData(write(record));
    records.saveAndFlush(row);
    changed(resource, logical(resource, row.getDataset()), "updated", record);
  }

  /** Deletes a record. */
  public void delete(MockResource resource, MockRecord row) {
    Map<String, Object> record = read(row);
    records.delete(row);
    changed(resource, logical(resource, row.getDataset()), "deleted", record);
  }

  /** Deletes the real records with these keys, for good. */
  public void deleteByKeys(MockResource resource, Collection<String> keys) {
    List<String> all = List.copyOf(keys);
    for (int from = 0; from < all.size(); from += CHUNK) {
      records.deleteByKeys(
          resource.getId(),
          resource.getLiveDataset(),
          all.subList(from, Math.min(from + CHUNK, all.size())));
    }
    events.publishEvent(
        RecordChangedEvent.many(resource.getProjectId(), resource.getId(), MockRecord.REAL));
  }

  /**
   * Takes the real records with these keys out of the list by moving them to a dataset of their
   * own, which an automatic snapshot keeps so the delete can be undone. Moving a row only changes
   * its dataset, so this costs about what deleting would.
   *
   * @return the dataset that holds them now
   */
  public UUID takeOut(MockResource resource, Collection<String> keys) {
    UUID apart = UUID.randomUUID();
    List<String> all = List.copyOf(keys);
    for (int from = 0; from < all.size(); from += CHUNK) {
      jdbc.update(
          "UPDATE resource_records SET dataset = :apart"
              + " WHERE resource_id = :resource AND dataset = :dataset AND record_key IN (:keys)",
          of(resource, MockRecord.REAL)
              .addValue("apart", apart)
              .addValue("keys", all.subList(from, Math.min(from + CHUNK, all.size()))));
    }
    events.publishEvent(
        RecordChangedEvent.many(resource.getProjectId(), resource.getId(), MockRecord.REAL));
    return apart;
  }

  /**
   * Puts back in the real list the records a dataset took out (see {@link #takeOut}), leaving out
   * any whose key is in the list again. The dataset keeps its rows, so this can be done again.
   *
   * @return how many came back
   */
  public int putBack(MockResource resource, UUID apart) {
    int back =
        jdbc.update(
            "INSERT INTO resource_records"
                + " (id, resource_id, dataset, record_key, position, data, search)"
                + " SELECT gen_random_uuid(), r.resource_id, :live, r.record_key, r.position,"
                + " r.data, r.search FROM resource_records r"
                + " WHERE r.resource_id = :resource AND r.dataset = :dataset"
                + " ON CONFLICT (resource_id, dataset, record_key) DO NOTHING",
            of(resource, apart).addValue("live", resource.getLiveDataset()));
    events.publishEvent(
        RecordChangedEvent.many(resource.getProjectId(), resource.getId(), MockRecord.REAL));
    return back;
  }

  /**
   * Deletes every record a scenario keeps apart, right away, for a dataset about to be filled again
   * under the same id. It goes resource by resource, through each one's index.
   */
  public void deleteDataset(UUID projectId, UUID dataset) {
    for (MockResource resource : resources.findAllByProjectIdOrderByBasePathAsc(projectId)) {
      records.deleteAllByResource(resource.getId(), dataset);
    }
  }

  /** Hands every record a scenario keeps apart to the trash, as the scenario goes. */
  public void trashDataset(UUID projectId, UUID dataset) {
    for (MockResource resource : resources.findAllByProjectIdOrderByBasePathAsc(projectId)) {
      trash(resource, dataset);
    }
  }

  /**
   * Hands a dataset of a resource to the trash: its rows stop counting at once (nothing points to
   * them) and {@link DatasetSweeper} deletes them in the background, a chunk at a time, so a large
   * list never holds up a request.
   */
  public void trash(MockResource resource, UUID dataset) {
    jdbc.update(
        "INSERT INTO dataset_trash (dataset, resource_id) VALUES (:dataset, :resource)",
        new MapSqlParameterSource()
            .addValue("dataset", dataset)
            .addValue("resource", resource.getId()));
  }

  // ---------------------------------------------------------------- writing whole lists

  /**
   * What replacing a whole list did: how many records the list has now and, for the real list, the
   * dataset that held the old ones. The caller decides where that one goes: an automatic snapshot
   * or the trash.
   */
  public record Replaced(int count, @Nullable UUID released) {}

  /** Puts these records in place of all the resource's real ones, in this order. */
  public int replaceAll(MockResource resource, List<Map<String, Object>> list) {
    return replaceAll(resource, MockRecord.REAL, list.iterator());
  }

  /** Puts these records in place of all the resource's ones in a dataset, in this order. */
  public int replaceAll(MockResource resource, UUID dataset, List<Map<String, Object>> list) {
    return replaceAll(resource, dataset, list.iterator());
  }

  /**
   * The same as {@link #replace}, with the old real records sent to the trash.
   *
   * @return how many records it keeps now
   */
  public int replaceAll(
      MockResource resource, UUID dataset, Iterator<Map<String, Object>> incoming) {
    return discarded(resource, replace(resource, dataset, incoming));
  }

  /**
   * Puts these records in place of all the resource's ones in a dataset, in this order, streaming
   * them to the database as they come (see {@link Writer}), so the list is never held at once.
   *
   * <p>For the real list the records go to a fresh dataset and the resource moves to it at the end:
   * until then the mock keeps serving the old ones, and if anything fails nothing changed.
   *
   * @throws BusinessRuleException when a record has no id, a repeated one, or there are too many
   */
  public Replaced replace(
      MockResource resource, UUID dataset, Iterator<Map<String, Object>> incoming) {
    UUID target = prepare(resource, dataset);
    int count;
    try (Writer writer = new Writer(resource, target, 0, 0)) {
      incoming.forEachRemaining(writer::add);
      count = writer.finish();
    }
    return settled(resource, dataset, target, count);
  }

  /**
   * Adds these records after the real ones, streaming them like {@link #replace}. A key already in
   * the list is refused by the database's unique index rather than looked up one by one; the
   * caller's transaction then undoes the whole import.
   *
   * @return how many records the list has now
   */
  public int append(MockResource resource, Iterator<Map<String, Object>> incoming) {
    UUID live = resource.getLiveDataset();
    long last = records.findLastPosition(resource.getId(), live).orElse(0L);
    int before = count(resource);
    int count;
    try (Writer writer = new Writer(resource, live, last, before)) {
      incoming.forEachRemaining(writer::add);
      count = writer.finish();
    }
    events.publishEvent(new RecordsLoadedEvent(count - before));
    events.publishEvent(
        RecordChangedEvent.many(resource.getProjectId(), resource.getId(), MockRecord.REAL));
    return count;
  }

  /**
   * Changes every real record with the function, in order, a chunk at a time. The new records go to
   * a fresh dataset that takes the place of the old one once all are written.
   *
   * @return how many records it keeps
   */
  public int rewrite(MockResource resource, UnaryOperator<Map<String, Object>> change) {
    return discarded(resource, copyChanged(resource, MockRecord.REAL, MockRecord.REAL, change));
  }

  /**
   * Copies the records of one dataset to another, in order, without leaving the database: all of
   * them, or the first ones up to the limit. The old real records, when the copy goes to the real
   * list, go to the trash.
   *
   * @return how many it copied
   */
  public int copy(MockResource resource, UUID from, UUID to, @Nullable Integer limit) {
    return discarded(resource, copyInDatabase(resource, from, to, limit));
  }

  /**
   * The same, returning the dataset the real list had, as restoring a snapshot needs to keep it.
   */
  public Replaced copyInDatabase(
      MockResource resource, UUID from, UUID to, @Nullable Integer limit) {
    UUID source = stored(resource, from);
    UUID target = prepare(resource, to);
    // One statement: Postgres reads and writes the rows itself, none travel to the server.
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
            new MapSqlParameterSource()
                .addValue("resource", resource.getId())
                .addValue("dataset", source)
                .addValue("to", target)
                .addValue("limit", limit));
    return settled(resource, to, target, copied);
  }

  /**
   * Writes the records of one dataset, changed by the function, to another, in order, a chunk at a
   * time.
   *
   * @return how many it wrote
   */
  public int copy(
      MockResource resource, UUID from, UUID to, UnaryOperator<Map<String, Object>> change) {
    return discarded(resource, copyChanged(resource, from, to, change));
  }

  private Replaced copyChanged(
      MockResource resource, UUID from, UUID to, UnaryOperator<Map<String, Object>> change) {
    // Read from where the records are now, before the target may move the real list.
    UUID source = stored(resource, from);
    UUID target = prepare(resource, to);
    int count;
    try (Writer writer = new Writer(resource, target, 0, 0)) {
      forEachText(
          resource, source, texts -> texts.forEach(text -> writer.add(change.apply(read(text)))));
      count = writer.finish();
    }
    return settled(resource, to, target, count);
  }

  /**
   * Where a whole list for a dataset is written: a fresh dataset for the real list (it becomes live
   * in {@link #settled}), or the scenario's own dataset, emptied first.
   */
  private UUID prepare(MockResource resource, UUID dataset) {
    if (MockRecord.REAL.equals(dataset)) {
      return UUID.randomUUID();
    }
    records.deleteAllByResource(resource.getId(), dataset);
    return dataset;
  }

  /**
   * Finishes writing a whole list: for the real list, points the resource to the new dataset (a
   * single-row update, so readers see the old list or the new one, never half) and gives back the
   * one it leaves.
   */
  private Replaced settled(MockResource resource, UUID dataset, UUID target, int count) {
    UUID released = null;
    if (MockRecord.REAL.equals(dataset)) {
      released = resource.getLiveDataset();
      resource.setLiveDataset(target);
      resources.saveAndFlush(resource);
    }
    events.publishEvent(new RecordsLoadedEvent(count));
    events.publishEvent(
        RecordChangedEvent.many(resource.getProjectId(), resource.getId(), dataset));
    return new Replaced(count, released);
  }

  /** Sends what a replace released to the trash, for callers that keep no snapshot of it. */
  private int discarded(MockResource resource, Replaced replaced) {
    if (replaced.released() != null) {
      trash(resource, replaced.released());
    }
    return replaced.count();
  }

  /**
   * Streams records to the database with Postgres' {@code COPY ... FROM STDIN}: one command opens a
   * channel and the rows follow as lines of text, which Postgres parses once and writes as they
   * arrive, without a statement and a round trip per row as batched INSERTs need. It is the same
   * path pg_restore uses, two to five times faster for large lists.
   *
   * <p>Rows are built in a buffer and sent every {@link #CHUNK} records, each chunk in a COPY of
   * its own, so memory stays the same whatever the size of the list. The copy is closed between
   * chunks on purpose: while one is open the connection takes nothing else, and the records often
   * come from a lazy source that reads them from the database on that same connection (a snapshot
   * being restored), which would wait forever on the copy. Each record is checked on the way: it
   * needs an id, none may repeat (only the keys are kept to tell) and the list may not pass the
   * limit.
   *
   * <p>It writes on the connection of the caller's transaction, so a failure anywhere undoes the
   * whole list. A writer that does not finish (an error, a refused record) rolls back, when closed,
   * to a savepoint taken before the first chunk: a refused COPY leaves the Postgres transaction
   * aborted, and the savepoint keeps that failure to the copy instead of every statement after it,
   * so the caller can still answer with the error and roll back cleanly.
   */
  private final class Writer implements AutoCloseable {

    private static final String COPY =
        "COPY resource_records (id, resource_id, dataset, record_key, position, data, search)"
            + " FROM STDIN";

    private final MockResource resource;
    private final String prefix;
    private final Set<String> keys = new HashSet<>();
    private final StringBuilder buffer = new StringBuilder(CHUNK * 256);
    private final int existing;
    private long position;
    private int pending;
    private int count;
    private @Nullable Connection connection;
    private @Nullable Savepoint savepoint;
    private boolean finished;

    /**
     * @param lastPosition the position after which the rows go
     * @param existing records the dataset already has, which count toward the limit
     */
    Writer(MockResource resource, UUID dataset, long lastPosition, int existing) {
      this.resource = resource;
      this.prefix = resource.getId() + "\t" + dataset + "\t";
      this.position = lastPosition;
      this.existing = existing;
    }

    void add(Map<String, Object> record) {
      if (existing + count >= properties.maxRecords()) {
        throw tooMany(properties.maxRecords());
      }
      String key = checkedKey(resource, record);
      if (!keys.add(key)) {
        throw new BusinessRuleException(
            resource.getIdField() + " must not repeat: " + key + " is in two records");
      }
      count++;
      String json = write(record);
      // One line per row, columns split by tabs, in the order COPY names them.
      buffer.append(UUID.randomUUID()).append('\t').append(prefix);
      escape(key);
      buffer.append('\t').append(++position).append('\t');
      escape(json);
      buffer.append('\t');
      escape(MockRecord.searchable(json));
      buffer.append('\n');
      if (++pending >= CHUNK) {
        send();
      }
    }

    /**
     * Ends the copy once every row is sent.
     *
     * @return how many records it wrote
     */
    int finish() {
      send();
      if (connection != null) {
        try {
          connection.releaseSavepoint(savepoint);
        } catch (SQLException e) {
          throw refused(e);
        }
      }
      finished = true;
      return count;
    }

    /** Sends the buffered rows in one copy, taking the savepoint before the first ones. */
    private void send() {
      if (pending == 0) {
        return;
      }
      CopyIn copy = null;
      try {
        if (connection == null) {
          DataSource source = Objects.requireNonNull(jdbc.getJdbcTemplate().getDataSource());
          connection = DataSourceUtils.getConnection(source);
          savepoint = connection.setSavepoint();
        }
        copy = connection.unwrap(PGConnection.class).getCopyAPI().copyIn(COPY);
        byte[] bytes = buffer.toString().getBytes(StandardCharsets.UTF_8);
        copy.writeToCopy(bytes, 0, bytes.length);
        copy.endCopy();
      } catch (SQLException e) {
        cancel(copy);
        throw refused(e);
      }
      buffer.setLength(0);
      pending = 0;
    }

    /**
     * Writes a value in COPY's text format: a backslash, a tab or a line break inside it would read
     * as the end of a column or a row, so each is written as an escape.
     */
    private void escape(String value) {
      for (int i = 0; i < value.length(); i++) {
        char c = value.charAt(i);
        switch (c) {
          case '\\' -> buffer.append("\\\\");
          case '\t' -> buffer.append("\\t");
          case '\n' -> buffer.append("\\n");
          case '\r' -> buffer.append("\\r");
          default -> buffer.append(c);
        }
      }
    }

    /** A repeated key is the client's mistake (appending one already in the list); the rest not. */
    private RuntimeException refused(SQLException e) {
      if ("23505".equals(e.getSQLState())) {
        return new BusinessRuleException(
            resource.getIdField()
                + " must not repeat: a record of the file is already in the list");
      }
      return new DataAccessResourceFailureException("Could not write the records", e);
    }

    /** Ends a copy that failed halfway, so the connection takes statements again. */
    private static void cancel(@Nullable CopyIn copy) {
      try {
        if (copy != null && copy.isActive()) {
          copy.cancelCopy();
        }
      } catch (SQLException e) {
        // The copy is over either way; the rollback to the savepoint clears what it left.
      }
    }

    @Override
    public void close() {
      try {
        // Undo what the copy wrote and clear the aborted state it may have left.
        if (!finished && connection != null && savepoint != null) {
          connection.rollback(savepoint);
        }
      } catch (SQLException e) {
        // The transaction is failing already; its rollback ends the copy either way.
      } finally {
        if (connection != null) {
          DataSourceUtils.releaseConnection(connection, jdbc.getJdbcTemplate().getDataSource());
        }
      }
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

  /** The parameters of a query on a dataset of the resource, with the real one resolved. */
  private static MapSqlParameterSource of(MockResource resource, UUID dataset) {
    return new MapSqlParameterSource()
        .addValue("resource", resource.getId())
        .addValue("dataset", stored(resource, dataset));
  }

  /**
   * Where a dataset's rows are stored. Callers name the real list {@link MockRecord#REAL} and a
   * scenario's by its id; the real list lives in the resource's current version, so only that one
   * is translated. This is the one place the translation happens.
   */
  static UUID stored(MockResource resource, UUID dataset) {
    return MockRecord.REAL.equals(dataset) ? resource.getLiveDataset() : dataset;
  }

  /** The other way round, for events, which name the real list REAL whatever its version. */
  private static UUID logical(MockResource resource, UUID dataset) {
    return dataset.equals(resource.getLiveDataset()) ? MockRecord.REAL : dataset;
  }

  private static int step(int count, int max) {
    return Math.max(1, (count + max - 1) / max);
  }

  private static @Nullable BigDecimal number(String text) {
    if (text.isBlank()) {
      return null;
    }
    try {
      BigDecimal number = new BigDecimal(text.strip());
      // One such as 1e999999999 takes as many digits once written out; no record has it.
      return Math.abs(number.scale()) > MAX_DIGITS ? null : number;
    } catch (NumberFormatException e) {
      return null;
    }
  }

  /** A field's value as a number in SQL, or null when it is not one. */
  private static String numberOf(String field) {
    String value = "r.fields -> CAST(:" + field + " AS text)";
    return "(CASE WHEN jsonb_typeof(" + value + ") = 'number' THEN (" + value + ")::numeric END)";
  }

  /**
   * A field's value as lower case text in SQL, with the rules for Unicode Postgres brings: they are
   * faster than the operating system's and the same everywhere.
   */
  private static String textOf(String field) {
    return "lower((r.fields ->> CAST(:" + field + " AS text)) COLLATE \"pg_c_utf8\")";
  }

  /**
   * Whether a field's value is one of these, written in JSON. It takes the value out of each record
   * only once, which is most of the work in a long list, and compares numbers by their value.
   */
  private static String isOneOf(
      String field, Collection<String> values, MapSqlParameterSource params) {
    List<String> each = new ArrayList<>();
    for (String value : values) {
      String name = field + "_" + each.size();
      params.addValue(name, value);
      each.add("CAST(:" + name + " AS jsonb)");
    }
    return "r.fields -> CAST(:" + field + " AS text) IN (" + String.join(", ", each) + ")";
  }

  /** The values in JSON a text stands for: itself and the number or true or false it reads as. */
  private List<String> sameAs(String text) {
    List<String> values = new ArrayList<>();
    values.add(write(withoutNulls(text)));
    BigDecimal number = number(text);
    if (number != null) {
      values.add(number.toString());
    }
    if (text.equals("true") || text.equals("false")) {
      values.add(text);
    }
    return values;
  }

  /** The list or object a text writes in JSON, or null when it writes neither. */
  private @Nullable String structured(String text) {
    if ((!text.startsWith("[") && !text.startsWith("{")) || text.contains("\\u0000")) {
      return null;
    }
    try {
      return write(jsonMapper.readValue(text, Object.class));
    } catch (JacksonException e) {
      return null;
    }
  }

  /** The text without null characters, which Postgres takes nowhere (see record_fields there). */
  private static String withoutNulls(String text) {
    return text.replace("\u0000", "");
  }

  private String where(RecordQuery query, MapSqlParameterSource params) {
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
      String field = "filter" + index;
      params.addValue(field, filter.field());
      List<String> exact = new ArrayList<>();
      List<String> texts = new ArrayList<>();
      boolean empty = false;
      for (String sent : filter.values()) {
        String value = withoutNulls(sent);
        String lower = value.toLowerCase(Locale.ROOT);
        BigDecimal number = number(value);
        String structure = structured(value);
        if (lower.equals(value.toUpperCase(Locale.ROOT))) {
          exact.addAll(sameAs(value));
        } else {
          texts.add(lower);
          if (number != null) {
            exact.add(number.toString());
          }
        }
        if (structure != null) {
          exact.add(structure);
        }
        empty |= value.isEmpty();
      }
      List<String> any = new ArrayList<>();
      if (!exact.isEmpty()) {
        any.add(isOneOf(field, exact, params));
      }
      if (!texts.isEmpty()) {
        any.add(textOf(field) + " IN (:texts" + index + ")");
        params.addValue("texts" + index, texts);
      }
      if (empty) {
        any.add(
            "coalesce(jsonb_typeof(r.fields -> CAST(:" + field + " AS text)), 'null') = 'null'");
      }
      where.append(" AND (").append(String.join(" OR ", any)).append(')');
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
      String field = "sort" + index;
      params.addValue(field, sort.field());
      String value =
          switch (sort.type()) {
            case INTEGER, NUMBER -> numberOf(field);
            case BOOLEAN ->
                "(CASE WHEN jsonb_typeof(r.fields -> CAST(:"
                    + field
                    + " AS text)) = 'boolean' THEN (r.fields -> CAST(:"
                    + field
                    + " AS text))::boolean END)";
            default -> textOf(field) + " COLLATE \"C\"";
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
