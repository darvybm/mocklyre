package com.darvybm.mocklyre.datagen;

import static org.assertj.core.api.Assertions.assertThat;

import com.darvybm.mocklyre.dto.request.ResourceFieldDto;
import com.darvybm.mocklyre.model.enums.DataLocale;
import com.darvybm.mocklyre.model.enums.FieldType;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.Period;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

class RecordGeneratorTest {

  /** The app's catalog of generators, which its mock runs with Faker.js. */
  private static final Path APP_CATALOG =
      Path.of("../mocklyre-app/src/features/resources/generators.ts");

  private static final Pattern EMAIL = Pattern.compile("^[a-z0-9._%+-]+@[a-z0-9.-]+\\.[a-z]+$");

  private final RecordGenerator generator = new RecordGenerator();

  /** Each generator of the app's catalog and the type of field it makes values for. */
  private static Map<String, FieldType> appCatalog() throws IOException {
    Matcher entries =
        Pattern.compile("make\\(\"([a-zA-Z0-9.]+)\",\\s*\"([A-Z]+)\"")
            .matcher(Files.readString(APP_CATALOG));
    Map<String, FieldType> catalog = new LinkedHashMap<>();
    while (entries.find()) {
      catalog.put(entries.group(1), FieldType.valueOf(entries.group(2)));
    }
    return catalog;
  }

  private static ResourceFieldDto field(
      String name, FieldType type, @Nullable String generator, @Nullable Object... args) {
    return new ResourceFieldDto(
        name, type, generator, Arrays.asList(args), true, false, null, null, null, null, null);
  }

  private List<Map<String, Object>> make(int count, ResourceFieldDto... fields) {
    return generator.generate(List.of(fields), count, DataLocale.ES_MX, path -> List.of());
  }

  private List<Object> values(String generatorKey, @Nullable Object... args) {
    return make(40, field("v", FieldType.STRING, generatorKey, args)).stream()
        .map(record -> record.get("v"))
        .toList();
  }

  @Test
  void knowsTheSameGeneratorsAsTheApp() throws IOException {
    Set<String> app = appCatalog().keySet();

    assertThat(app).hasSizeGreaterThan(60);
    assertThat(RecordGenerator.generatorKeys()).containsExactlyInAnyOrderElementsOf(app);
  }

  /** Every generator, in every language, makes values of the type the app files it under. */
  @Test
  void everyGeneratorMakesValuesOfItsTypeInEveryLanguage() throws IOException {
    Map<String, FieldType> catalog = appCatalog();
    List<ResourceFieldDto> fields =
        catalog.entrySet().stream()
            .map(entry -> field(entry.getKey(), entry.getValue(), entry.getKey()))
            .toList();

    for (DataLocale locale : DataLocale.values()) {
      for (Map<String, Object> record : generator.generate(fields, 15, locale, path -> List.of())) {
        catalog.forEach((key, type) -> {
          Object value = record.get(key);
          String where = key + " in " + locale + ": " + value;
          assertThat(value).as(where).isNotNull();
          switch (type) {
            case STRING -> {
              assertThat(value).as(where).isInstanceOf(String.class);
              if (!key.startsWith("source.")) {
                assertThat((String) value).as(where).isNotBlank();
              }
            }
            case INTEGER -> assertThat(value).as(where).isInstanceOfAny(Integer.class, Long.class);
            case NUMBER -> assertThat(value).as(where).isInstanceOf(Number.class);
            case BOOLEAN -> assertThat(value).as(where).isInstanceOf(Boolean.class);
            case DATE -> assertThat(isDate((String) value)).as(where).isTrue();
            case UUID -> assertThat(UUID.fromString((String) value)).as(where).isNotNull();
            default -> throw new AssertionError("No generator makes " + type);
          }
        });
        assertThat((String) record.get("internet.email")).matches(EMAIL);
      }
    }
  }

  private static boolean isDate(String value) {
    try {
      Instant.parse(value);
      return true;
    } catch (RuntimeException notAnInstant) {
      return LocalDate.parse(value) != null;
    }
  }

  @Test
  void numbersKeepToTheirRangeAndDecimals() {
    assertThat(values("number.int", 5, 10))
        .allSatisfy(value -> assertThat(((Number) value).longValue()).isBetween(5L, 10L));
    assertThat(values("commerce.price", 5, 60, 2))
        .allSatisfy(value -> {
          assertThat(((Number) value).doubleValue()).isBetween(5.0, 60.0);
          assertThat(BigDecimal.valueOf((Double) value).scale()).isLessThanOrEqualTo(2);
        });
    assertThat(values("location.latitude"))
        .allSatisfy(value -> {
          assertThat(((Number) value).doubleValue()).isBetween(-90.0, 90.0);
          assertThat(BigDecimal.valueOf((Double) value).scale()).isLessThanOrEqualTo(4);
        });
    assertThat(values("number.float", 0, 1, 0))
        .allSatisfy(value -> assertThat((Double) value).isIn(0.0, 1.0));
    assertThat(values("datatype.boolean", 0)).containsOnly(false);
    assertThat(values("datatype.boolean", 1)).containsOnly(true);
  }

  @Test
  void textKeepsToItsLengthAndPattern() {
    assertThat(values("lorem.words", 4))
        .allSatisfy(value -> assertThat(((String) value).split(" ")).hasSize(4));
    assertThat(values("lorem.sentence", 6))
        .allSatisfy(value -> assertThat(((String) value).split(" ")).hasSize(6));
    assertThat(values("lorem.paragraph", 2))
        .allSatisfy(value -> assertThat(((String) value).chars().filter(c -> c == '.')).hasSize(2));
    assertThat(values("lorem.slug", 3))
        .allSatisfy(value -> assertThat((String) value).matches("^[^-\\s]+-[^-\\s]+-[^-\\s]+$"));
    assertThat(values("string.alphanumeric", 10))
        .allSatisfy(value -> assertThat((String) value).matches("^[A-Za-z0-9]{10}$"));
    assertThat(values("string.numeric", 5))
        .allSatisfy(value -> assertThat((String) value).matches("^[0-9]{5}$"));
    assertThat(values("internet.password", 16))
        .allSatisfy(value -> assertThat((String) value).hasSize(16));
    assertThat(values("helpers.fromRegExp", "[A-Z]{2}-[0-9]{3}"))
        .allSatisfy(value -> assertThat((String) value).matches("^[A-Z]{2}-[0-9]{3}$"));
    assertThat(values("image.url", 300, 200))
        .allSatisfy(value -> assertThat((String) value).endsWith("/300/200"));
  }

  @Test
  void datesFallInTheirWindow() {
    Instant now = Instant.now();
    assertThat(values("date.recent", 2))
        .allSatisfy(value ->
            assertThat(Instant.parse((String) value))
                .isBetween(now.minus(Duration.ofDays(2)).minusSeconds(5), now.plusSeconds(5)));
    assertThat(values("date.soon", 2))
        .allSatisfy(value ->
            assertThat(Instant.parse((String) value))
                .isBetween(now.minusSeconds(5), now.plus(Duration.ofDays(2)).plusSeconds(5)));
    assertThat(values("date.past", 1))
        .allSatisfy(value ->
            assertThat(Instant.parse((String) value)).isAfter(now.minus(Duration.ofDays(366))));
    assertThat(values("date.birthdate", 20, 30))
        .allSatisfy(value ->
            assertThat(Period.between(LocalDate.parse((String) value), LocalDate.now()).getYears())
                .isBetween(20, 30));
  }

  @Test
  void manualFieldsAreLeftForAPerson() {
    ResourceFieldDto code =
        new ResourceFieldDto(
            "code",
            FieldType.STRING,
            RecordGenerator.MANUAL,
            List.of(),
            true,
            true,
            null,
            null,
            null,
            null,
            null);
    ResourceFieldDto contact =
        new ResourceFieldDto(
            "contact",
            FieldType.OBJECT,
            null,
            List.of(),
            false,
            false,
            null,
            null,
            null,
            List.of(
                field("active", FieldType.BOOLEAN, RecordGenerator.MANUAL),
                field("phones", FieldType.ARRAY, RecordGenerator.MANUAL)),
            null);
    // Long enough to be made on several threads too.
    assertThat(
            generator.generate(List.of(code, contact), 2_500, DataLocale.ES_MX, path -> List.of()))
        .allSatisfy(record -> {
          assertThat(record).containsEntry("code", null);
          assertThat(record.get("contact"))
              .isEqualTo(java.util.Map.of("active", false, "phones", List.of()));
        });
  }

  @Test
  void objectsArraysFixedValuesAndWeights() {
    ResourceFieldDto address =
        new ResourceFieldDto(
            "address",
            FieldType.OBJECT,
            null,
            List.of(),
            true,
            false,
            null,
            null,
            null,
            List.of(field("city", FieldType.STRING, "location.city")),
            null);
    ResourceFieldDto tags =
        new ResourceFieldDto(
            "tags",
            FieldType.ARRAY,
            null,
            List.of(2, 2),
            true,
            false,
            null,
            null,
            null,
            null,
            field("", FieldType.STRING, "word.noun"));
    ResourceFieldDto kind =
        new ResourceFieldDto(
            "kind",
            FieldType.STRING,
            RecordGenerator.FIXED,
            List.of(),
            true,
            false,
            null,
            null,
            "book",
            null,
            null);
    ResourceFieldDto status =
        new ResourceFieldDto(
            "status",
            FieldType.STRING,
            RecordGenerator.ONE_OF,
            List.of("common", "rare"),
            true,
            false,
            null,
            List.of(1.0, 0.0),
            null,
            null,
            null);

    List<Map<String, Object>> records = make(100, address, tags, kind, status);

    assertThat(records)
        .allSatisfy(record -> {
          assertThat(List.copyOf(((Map<?, ?>) record.get("address")).keySet()))
              .isEqualTo(List.of("city"));
          assertThat((List<?>) record.get("tags"))
              .hasSize(2)
              .allSatisfy(tag -> assertThat(tag).isInstanceOf(String.class));
          assertThat(record.get("kind")).isEqualTo("book");
        });
    assertThat(records.stream().filter(record -> "common".equals(record.get("status"))))
        .hasSizeGreaterThan(95);
  }

  @Test
  void optionalFieldsAreSometimesEmpty() {
    ResourceFieldDto nickname =
        new ResourceFieldDto(
            "nickname",
            FieldType.STRING,
            "internet.username",
            List.of(),
            false,
            false,
            null,
            null,
            null,
            null,
            null);

    long empty =
        make(400, nickname).stream().filter(record -> record.get("nickname") == null).count();

    assertThat(empty).isBetween(20L, 120L);
  }

  @Test
  void uniqueFieldsNeverRepeat() {
    ResourceFieldDto code =
        new ResourceFieldDto(
            "code",
            FieldType.STRING,
            RecordGenerator.ONE_OF,
            List.of("a", "b"),
            true,
            true,
            null,
            null,
            null,
            null,
            null);

    List<Map<String, Object>> records = make(10, code);

    assertThat(records.stream().map(record -> record.get("code")).distinct()).hasSize(10);
  }

  /** A unique number that runs out of values in its range stays a number. */
  @Test
  void uniqueNumbersStayNumbers() {
    ResourceFieldDto seat =
        new ResourceFieldDto(
            "seat",
            FieldType.INTEGER,
            "number.int",
            List.of(1, 3),
            true,
            true,
            null,
            null,
            null,
            null,
            null);

    List<Object> seats = make(10, seat).stream().map(record -> record.get("seat")).toList();

    assertThat(seats)
        .doesNotHaveDuplicates()
        .allSatisfy(value -> assertThat(value).isInstanceOf(Number.class));
  }

  /** The id field is filled and unique whatever its name, type or optionality. */
  @Test
  void theIdFieldIsAlwaysFilledAndUnique() {
    ResourceFieldDto sku =
        new ResourceFieldDto(
            "sku", FieldType.STRING, null, List.of(), false, false, null, null, null, null, null);
    ResourceFieldDto code = field("code", FieldType.INTEGER, null);
    ResourceFieldDto word = field("word", FieldType.STRING, "lorem.word");

    for (ResourceFieldDto id : List.of(sku, code, word)) {
      List<Object> ids =
          generator
              .generate(List.of(id), 60, DataLocale.ES_MX, path -> List.of(), id.name())
              .stream()
              .map(record -> record.get(id.name()))
              .toList();

      assertThat(ids).as(id.name()).doesNotContainNull().doesNotHaveDuplicates();
    }
    assertThat(
            generator
                .generate(List.of(code), 3, DataLocale.ES_MX, path -> List.of(), "code")
                .stream()
                .map(record -> record.get("code")))
        .containsExactly(1, 2, 3);
    assertThat(
            generator
                .generate(List.of(sku), 1, DataLocale.ES_MX, path -> List.of(), "sku")
                .getFirst()
                .get("sku"))
        .satisfies(value -> assertThat(UUID.fromString((String) value)).isNotNull());
  }

  @Test
  void referencesPickExistingIds() {
    ResourceFieldDto owner =
        new ResourceFieldDto(
            "ownerId",
            FieldType.INTEGER,
            null,
            List.of(),
            true,
            false,
            "/owners",
            null,
            null,
            null,
            null);

    List<Map<String, Object>> records =
        generator.generate(List.of(owner), 20, DataLocale.ES_MX, path -> List.of(7, 8));

    assertThat(records).allSatisfy(record -> assertThat(record.get("ownerId")).isIn(7, 8));
  }

  @Test
  void makesLongListsOnSeveralThreadsKeepingOrderAndUniqueValues() {
    ResourceFieldDto id = field("id", FieldType.INTEGER, null);
    ResourceFieldDto code =
        new ResourceFieldDto(
            "code",
            FieldType.STRING,
            RecordGenerator.ONE_OF,
            List.of("a", "b", "c"),
            true,
            true,
            null,
            null,
            null,
            null,
            null);
    ResourceFieldDto owner =
        new ResourceFieldDto(
            "ownerId",
            FieldType.INTEGER,
            null,
            List.of(),
            true,
            false,
            "/owners",
            null,
            null,
            null,
            null);
    List<Map<String, Object>> records =
        generator.generate(
            List.of(id, code, owner), 6000, DataLocale.ES_MX, path -> List.of(1, 2), "id");

    assertThat(records).hasSize(6000);
    assertThat(records.get(0).get("id")).isEqualTo(1);
    assertThat(records.getLast().get("id")).isEqualTo(6000);
    assertThat(records.stream().map(record -> record.get("code")).distinct()).hasSize(6000);
    assertThat(records).allSatisfy(record -> assertThat(record.get("ownerId")).isIn(1, 2));
  }
}
