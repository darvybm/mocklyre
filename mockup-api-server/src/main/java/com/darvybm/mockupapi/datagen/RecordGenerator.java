package com.darvybm.mockupapi.datagen;

import com.darvybm.mockupapi.dto.request.ResourceFieldDto;
import com.darvybm.mockupapi.model.enums.DataLocale;
import com.darvybm.mockupapi.model.enums.FieldType;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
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

  /** Optional fields are left empty now and then, as real data is. */
  static final double OPTIONAL_EMPTY_RATE = 0.15;

  private static final int UNIQUE_ATTEMPTS = 20;
  private static final int DEFAULT_ARRAY_MAX = 3;

  /** The ids of the resource at a base path, for fields that point to it. */
  @FunctionalInterface
  public interface IdsOf extends Function<String, List<Object>> {}

  /** Whether a field may use the generator: a known one, a pseudo generator, or none. */
  public static boolean isKnown(@Nullable String generator) {
    return generator == null
        || ONE_OF.equals(generator)
        || FIXED.equals(generator)
        || Generators.exists(generator);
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
    Run run = new Run(new Faker(locale.locale()), idsOf, fields.size(), idField);
    List<Map<String, Object>> records = new ArrayList<>(count);
    for (int index = 0; index < count; index++) {
      records.add(run.record(fields, index, true));
    }
    return records;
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
    private final @Nullable String idField;

    Run(Faker faker, IdsOf idsOf, int fieldCount, @Nullable String idField) {
      this.faker = faker;
      this.idsOf = idsOf;
      this.idField = idField;
      this.taken = new ArrayList<>(fieldCount);
      for (int i = 0; i < fieldCount; i++) {
        taken.add(new HashSet<>());
      }
    }

    Map<String, Object> record(List<ResourceFieldDto> fields, int index, boolean topLevel) {
      Map<String, Object> record = new LinkedHashMap<>();
      for (int at = 0; at < fields.size(); at++) {
        ResourceFieldDto field = fields.get(at);
        boolean identifies = topLevel && field.name().equals(idField);
        if (!identifies && !field.required() && faker.random().nextDouble() < OPTIONAL_EMPTY_RATE) {
          record.put(field.name(), null);
          continue;
        }
        Object value = identifies ? id(field, index) : value(field, index);
        if (topLevel && (field.unique() || identifies)) {
          Set<String> seen = taken.get(at);
          for (int attempt = 0;
              (value == null || seen.contains(key(value))) && attempt < UNIQUE_ATTEMPTS;
              attempt++) {
            value = value(field, index);
          }
          if (value == null || seen.contains(key(value))) {
            value = unused(value, seen, index);
          }
          seen.add(key(value));
        }
        record.put(field.name(), value);
      }
      return record;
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
    private static Object unused(@Nullable Object value, Set<String> seen, int index) {
      if (value instanceof Number number) {
        double largest = number.doubleValue();
        for (String taken : seen) {
          try {
            largest = Math.max(largest, Double.parseDouble(taken));
          } catch (NumberFormatException ignored) {
            // Not a number: it cannot clash with the one picked here.
          }
        }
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
