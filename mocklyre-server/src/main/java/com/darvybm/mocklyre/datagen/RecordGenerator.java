package com.darvybm.mocklyre.datagen;

import com.darvybm.mocklyre.dto.request.ResourceFieldDto;
import com.darvybm.mocklyre.model.enums.DataLocale;
import com.darvybm.mocklyre.model.enums.FieldType;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.IntStream;
import net.datafaker.Faker;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * Makes up records from a resource's fields, as the app's mock does: generators, one of a list
 * (optionally weighted), fixed values, nested objects and arrays, references to another resource's
 * ids, unique values, and optional fields left empty now and then.
 */
@Component
public class RecordGenerator {

  public static final String ONE_OF = "oneOf";
  public static final String FIXED = "fixed";

  /** Values a person types: none is made up for them. */
  public static final String MANUAL = "manual";

  /** Optional fields are left empty now and then, as real data is. */
  static final double OPTIONAL_EMPTY_RATE = 0.15;

  private static final int UNIQUE_ATTEMPTS = 20;

  /** Values a unique field may fail to find by retrying before it stops retrying. */
  private static final int MAX_MISSES = 100;

  private static final int DEFAULT_ARRAY_MAX = 3;

  /** The ids of the resource at a base path, for fields that point to it. */
  @FunctionalInterface
  public interface IdsOf extends Function<String, List<Object>> {}

  /** Whether a field may use the generator: a known one, a pseudo generator, or none. */
  public static boolean isKnown(@Nullable String generator) {
    return generator == null
        || ONE_OF.equals(generator)
        || FIXED.equals(generator)
        || MANUAL.equals(generator)
        || Generators.exists(generator);
  }

  /** Whether a person types the field's values. */
  public static boolean isManual(ResourceFieldDto field) {
    return MANUAL.equals(field.generator());
  }

  /** Whether a person types the field's values, or some of those inside the object it is. */
  private static boolean holdsManual(ResourceFieldDto field) {
    return isManual(field)
        || (field.type() == FieldType.OBJECT
            && field.generator() == null
            && field.fields() != null
            && field.fields().stream().anyMatch(RecordGenerator::holdsManual));
  }

  /** Every generator key, in catalog order. */
  public static Set<String> generatorKeys() {
    return Generators.keys();
  }

  public List<Map<String, Object>> generate(
      List<ResourceFieldDto> fields, int count, DataLocale locale, IdsOf idsOf) {
    return generate(fields, count, locale, idsOf, null);
  }

  /**
   * Records whose id field, when given, always has a value no other record has: the record's
   * position for an INTEGER field without a generator, a UUID for other fields without one, and the
   * field's own generator, retried until unique, otherwise.
   */
  public List<Map<String, Object>> generate(
      List<ResourceFieldDto> fields,
      int count,
      DataLocale locale,
      IdsOf idsOf,
      @Nullable String idField) {
    Batch batch = batch(fields, locale, idsOf, idField, count);
    List<Map<String, Object>> records = new ArrayList<>(count);
    for (int index = 0; index < count; index++) {
      records.add(batch.next());
    }
    return records;
  }

  /**
   * Records made one at a time, as {@link #generate} makes them, for lists too long to hold at
   * once: only the values unique fields used are kept. Long lists are made a block at a time on
   * several threads, each with a faker of its own; unique values are then checked in order.
   *
   * @param count how many records will be asked for, to tell whether threads are worth it
   */
  public Batch batch(
      List<ResourceFieldDto> fields,
      DataLocale locale,
      IdsOf idsOf,
      @Nullable String idField,
      int count) {
    // Ids that fields point to are read here, in the caller's thread and transaction.
    Map<String, List<Object>> ids = new HashMap<>();
    references(fields, path -> ids.computeIfAbsent(path, idsOf::apply));
    IdsOf known = path -> ids.getOrDefault(path, List.of());
    return new Batch(
        new Run(new Faker(locale.locale()), known, fields.size(), idField),
        fields,
        locale,
        known,
        idField,
        count);
  }

  private static void references(
      @Nullable List<ResourceFieldDto> fields, java.util.function.Consumer<String> found) {
    if (fields == null) {
      return;
    }
    for (ResourceFieldDto field : fields) {
      if (field.references() != null) {
        found.accept(field.references());
      }
      references(field.fields(), found);
      if (field.items() != null) {
        references(List.of(field.items()), found);
      }
    }
  }

  /** The next records of one list: each call gives the record after the last. */
  public static final class Batch {

    /** Records each thread makes at once. */
    private static final int BLOCK = 500;

    /** Lists shorter than this are made in the caller's thread. */
    private static final int PARALLEL_FROM = 2_000;

    private final Run run;
    private final List<ResourceFieldDto> fields;
    private final DataLocale locale;
    private final IdsOf idsOf;
    private final @Nullable String idField;
    private final ArrayDeque<Map<String, Object>> ready = new ArrayDeque<>();
    private int remaining;
    private int index;

    private Batch(
        Run run,
        List<ResourceFieldDto> fields,
        DataLocale locale,
        IdsOf idsOf,
        @Nullable String idField,
        int count) {
      this.run = run;
      this.fields = fields;
      this.locale = locale;
      this.idsOf = idsOf;
      this.idField = idField;
      this.remaining = count;
    }

    public Map<String, Object> next() {
      if (remaining < PARALLEL_FROM && ready.isEmpty()) {
        remaining--;
        return run.record(fields, index++, true);
      }
      if (ready.isEmpty()) {
        fill();
      }
      return ready.removeFirst();
    }

    /** Makes the next blocks on several threads, then keeps unique values unique in order. */
    private void fill() {
      int threads = Math.max(1, Runtime.getRuntime().availableProcessors());
      int size = Math.max(1, Math.min(remaining, BLOCK * threads));
      int blocks = (size + BLOCK - 1) / BLOCK;
      int first = index;
      List<List<Map<String, Object>>> made =
          IntStream.range(0, blocks)
              .parallel()
              .mapToObj(block -> {
                Run worker = new Run(new Faker(locale.locale()), idsOf, fields.size(), idField);
                int from = first + block * BLOCK;
                int to = Math.min(first + size, from + BLOCK);
                List<Map<String, Object>> list = new ArrayList<>(to - from);
                for (int at = from; at < to; at++) {
                  list.add(worker.draft(fields, at));
                }
                return list;
              })
              .toList();
      for (List<Map<String, Object>> list : made) {
        for (Map<String, Object> record : list) {
          run.makeUnique(fields, record, index++);
          ready.add(record);
        }
      }
      remaining -= size;
    }
  }

  /**
   * One value of a generator by its catalog key, such as {@code person.fullName}, with its default
   * arguments; {@code null} when there is no such generator.
   */
  public static @Nullable Object fake(String key, Faker faker) {
    return Generators.exists(key) ? Generators.call(key, faker, List.of()) : null;
  }

  /** A faker for the data language that draws from this random, such as a seeded one. */
  public static Faker faker(DataLocale locale, java.util.Random random) {
    return new Faker(locale.locale(), random);
  }

  /**
   * One record made with this faker: with a seeded one, the same values each time. Unique fields
   * are not checked, as one record has nothing to repeat.
   */
  public Map<String, Object> one(List<ResourceFieldDto> fields, Faker faker, IdsOf idsOf) {
    return new Run(faker, idsOf, fields.size(), null).record(fields, 0, false);
  }

  /** One batch of records: the faker and the values unique fields already used. */
  private static final class Run {

    private final Faker faker;
    private final IdsOf idsOf;
    private final List<Set<String>> taken;
    private final double[] largest;
    private final int[] misses;
    private final @Nullable String idField;

    Run(Faker faker, IdsOf idsOf, int fieldCount, @Nullable String idField) {
      this.faker = faker;
      this.idsOf = idsOf;
      this.idField = idField;
      this.taken = new ArrayList<>(fieldCount);
      this.largest = new double[fieldCount];
      this.misses = new int[fieldCount];
      java.util.Arrays.fill(largest, Double.NEGATIVE_INFINITY);
      for (int i = 0; i < fieldCount; i++) {
        taken.add(new HashSet<>());
      }
    }

    Map<String, Object> record(List<ResourceFieldDto> fields, int index, boolean topLevel) {
      Map<String, Object> record = new LinkedHashMap<>();
      for (int at = 0; at < fields.size(); at++) {
        ResourceFieldDto field = fields.get(at);
        boolean identifies = topLevel && field.name().equals(idField);
        if (!identifies && leftEmpty(field)) {
          record.put(field.name(), null);
          continue;
        }
        Object value = identifies ? id(field, index) : value(field, index);
        if (topLevel && ((field.unique() && !isManual(field)) || identifies)) {
          value = unique(field, at, index, value);
        }
        record.put(field.name(), value);
      }
      return record;
    }

    /** A top-level record without checking unique values, for {@link #makeUnique} later. */
    Map<String, Object> draft(List<ResourceFieldDto> fields, int index) {
      Map<String, Object> record = new LinkedHashMap<>();
      for (ResourceFieldDto field : fields) {
        boolean identifies = field.name().equals(idField);
        if (!identifies && leftEmpty(field)) {
          record.put(field.name(), null);
          continue;
        }
        record.put(field.name(), identifies ? id(field, index) : value(field, index));
      }
      return record;
    }

    /** Whether an optional field has no value this time; never one a person fills in. */
    private boolean leftEmpty(ResourceFieldDto field) {
      return !field.required()
          && !holdsManual(field)
          && faker.random().nextDouble() < OPTIONAL_EMPTY_RATE;
    }

    /**
     * Gives a drafted record's unique fields values no earlier record has. An optional field left
     * empty stays empty.
     */
    void makeUnique(List<ResourceFieldDto> fields, Map<String, Object> record, int index) {
      for (int at = 0; at < fields.size(); at++) {
        ResourceFieldDto field = fields.get(at);
        boolean identifies = field.name().equals(idField);
        Object value = record.get(field.name());
        if (!((field.unique() && !isManual(field)) || identifies)
            || (value == null && !identifies && !field.required())) {
          continue;
        }
        record.put(field.name(), unique(field, at, index, value));
      }
    }

    /** The value, or another one, that no earlier record has in the field; then it is taken. */
    private Object unique(ResourceFieldDto field, int at, int index, @Nullable Object value) {
      Set<String> seen = taken.get(at);
      // A field that kept repeating has run out of new values: no more retries for it.
      int attempts = misses[at] > MAX_MISSES ? 0 : UNIQUE_ATTEMPTS;
      for (int attempt = 0;
          (value == null || seen.contains(key(value))) && attempt < attempts;
          attempt++) {
        value = value(field, index);
      }
      if (value == null || seen.contains(key(value))) {
        misses[at]++;
        value = unused(value, largest[at], index);
      }
      seen.add(key(value));
      if (value instanceof Number number) {
        largest[at] = Math.max(largest[at], number.doubleValue());
      }
      return value;
    }

    /** A record's id: its position or a UUID when the field has no generator of its own. */
    private @Nullable Object id(ResourceFieldDto field, int index) {
      if (field.generator() != null || field.references() != null) {
        return value(field, index);
      }
      return field.type() == FieldType.INTEGER ? index + 1 : faker.internet().uuid();
    }

    /**
     * A value of the same kind nobody has, once retries ran out: the next whole number past the
     * largest taken, or the value with the record's position after it.
     */
    private static Object unused(@Nullable Object value, double largestTaken, int index) {
      if (value instanceof Number number) {
        double largest = Math.max(number.doubleValue(), largestTaken);
        long next = (long) Math.floor(largest) + 1;
        return value instanceof Double || value instanceof Float ? (double) next : next;
      }
      return (value == null ? "" : value + "-") + (index + 1);
    }

    private @Nullable Object value(ResourceFieldDto field, int index) {
      if (field.references() != null) {
        List<Object> ids = idsOf.apply(field.references());
        return ids.isEmpty() ? null : ids.get(faker.random().nextInt(ids.size()));
      }
      String generator = field.generator();
      if (FIXED.equals(generator)) {
        return field.value();
      }
      if (ONE_OF.equals(generator)) {
        return oneOf(field);
      }
      if (MANUAL.equals(generator)) {
        return blank(field.type());
      }
      if (field.type() == FieldType.OBJECT && generator == null) {
        return record(field.fields() == null ? List.of() : field.fields(), index, false);
      }
      if (field.type() == FieldType.ARRAY && generator == null) {
        return array(field, index);
      }
      if (generator != null && Generators.exists(generator)) {
        return Generators.call(generator, faker, field.args());
      }
      return plain(field, index);
    }

    private @Nullable Object oneOf(ResourceFieldDto field) {
      List<?> options = field.args();
      if (options.isEmpty()) {
        return null;
      }
      List<Double> weights = field.weights();
      if (weights == null || weights.isEmpty()) {
        return options.get(faker.random().nextInt(options.size()));
      }
      double total = 0;
      for (int i = 0; i < options.size(); i++) {
        total += weight(weights, i);
      }
      double pick = faker.random().nextDouble() * total;
      for (int i = 0; i < options.size(); i++) {
        pick -= weight(weights, i);
        if (pick < 0) {
          return options.get(i);
        }
      }
      return options.getLast();
    }

    private static double weight(List<Double> weights, int index) {
      Double weight = index < weights.size() ? weights.get(index) : null;
      return Math.max(weight == null ? 1 : weight, 0.0001);
    }

    private List<Object> array(ResourceFieldDto field, int index) {
      ResourceFieldDto item = field.items();
      if (item == null) {
        return List.of();
      }
      Args args = new Args(field.args());
      int low = Math.max(0, args.integer(0, 1));
      int high = Math.max(low, args.integer(1, Math.max(low, DEFAULT_ARRAY_MAX)));
      int size = low + faker.random().nextInt(high - low + 1);
      List<Object> values = new ArrayList<>(size);
      for (int i = 0; i < size; i++) {
        values.add(value(item, index));
      }
      return values;
    }

    /** What a manual field has until someone types its value: off, an empty list, or nothing. */
    private static @Nullable Object blank(FieldType type) {
      return switch (type) {
        case BOOLEAN -> false;
        case ARRAY -> List.of();
        default -> null;
      };
    }

    private Object plain(ResourceFieldDto field, int index) {
      return switch (field.type()) {
        case UUID -> faker.internet().uuid();
        case INTEGER ->
            "id".equals(field.name()) ? index + 1 : faker.number().numberBetween(1, 101);
        case NUMBER -> Math.round(faker.random().nextDouble(0, 1000) * 100) / 100.0;
        case BOOLEAN -> faker.random().nextBoolean();
        case DATE -> Generators.call("date.recent", faker, List.of(90));
        case OBJECT -> Map.of();
        case ARRAY -> List.of();
        case STRING -> faker.lorem().word();
      };
    }

    private static String key(@Nullable Object value) {
      return String.valueOf(value);
    }
  }
}
