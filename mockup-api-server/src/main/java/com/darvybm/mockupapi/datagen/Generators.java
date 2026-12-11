package com.darvybm.mockupapi.datagen;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.BiFunction;
import net.datafaker.Faker;

/**
 * The fake data generators a resource field can use, by the key the app shows: the same catalog as
 * the app's (src/features/resources/generators.ts), where the mock runs Faker.js. Arguments come by
 * position, in the order the catalog lists them.
 */
final class Generators {

  private static final int DAY_SECONDS = 86_400;
  private static final Map<String, BiFunction<Faker, Args, Object>> CALLS = new LinkedHashMap<>();

  static {
    put(
        "person.fullName",
        (faker, args) -> faker.name().firstName() + " " + faker.name().lastName());
    put("person.firstName", (faker, args) -> faker.name().firstName());
    put("person.lastName", (faker, args) -> faker.name().lastName());
    put("person.jobTitle", (faker, args) -> faker.job().title());
    put("person.bio", (faker, args) -> faker.job().title() + ", " + faker.hobby().activity());
    put(
        "date.birthdate",
        (faker, args) ->
            faker.timeAndDate().birthday(args.integer(0, 18), args.integer(1, 80)).toString());

    put(
        "internet.email",
        (faker, args) -> faker.internet().emailAddress().toLowerCase(Locale.ROOT));
    put(
        "internet.username",
        (faker, args) -> faker.credentials().username().toLowerCase(Locale.ROOT));
    put(
        "internet.password",
        (faker, args) -> {
          int length = Math.clamp(args.integer(0, 12), 4, 128);
          return faker.credentials().password(length, length, true, false, true);
        });
    put("internet.url", (faker, args) -> faker.internet().url());
    put("internet.domainName", (faker, args) -> faker.internet().domainName());
    put("internet.ip", (faker, args) -> faker.internet().ipV4Address());
    put("internet.ipv6", (faker, args) -> faker.internet().ipV6Address());
    put("phone.number", (faker, args) -> faker.phoneNumber().phoneNumber());

    put("location.streetAddress", (faker, args) -> faker.address().streetAddress());
    put("location.city", (faker, args) -> faker.address().city());
    put("location.state", (faker, args) -> faker.address().state());
    put("location.country", (faker, args) -> faker.address().country());
    put("location.countryCode", (faker, args) -> faker.address().countryCode());
    put("location.zipCode", (faker, args) -> faker.address().zipCode());
    put("location.latitude", (faker, args) -> decimal(faker, args, -90, 90, 4));
    put("location.longitude", (faker, args) -> decimal(faker, args, -180, 180, 4));

    put("company.name", (faker, args) -> faker.company().name());
    put("company.catchPhrase", (faker, args) -> faker.company().catchPhrase());
    put("commerce.productName", (faker, args) -> faker.commerce().productName());
    put("commerce.department", (faker, args) -> faker.commerce().department());
    put("commerce.price", (faker, args) -> decimal(faker, args, 1, 1000, 2));
    put("commerce.isbn", (faker, args) -> faker.code().isbn13(true));
    put("finance.amount", (faker, args) -> decimal(faker, args, 1, 1000, 2));
    put("finance.currencyCode", (faker, args) -> faker.money().currencyCode());
    put("finance.accountNumber", (faker, args) -> faker.number().digits(8));

    put("book.title", (faker, args) -> faker.book().title());
    put("book.author", (faker, args) -> faker.book().author());
    put("book.genre", (faker, args) -> faker.book().genre());
    put("book.publisher", (faker, args) -> faker.book().publisher());
    put("music.genre", (faker, args) -> faker.music().genre());
    put("music.songName", (faker, args) -> capitalize(String.join(" ", faker.lorem().words(3))));

    put("lorem.word", (faker, args) -> faker.lorem().word());
    put(
        "lorem.words",
        (faker, args) -> String.join(" ", faker.lorem().words(Math.max(1, args.integer(0, 3)))));
    put(
        "lorem.sentence",
        (faker, args) -> faker.lorem().sentence(Math.clamp(args.integer(0, 6), 1, 100), 0));
    put(
        "lorem.paragraph",
        (faker, args) ->
            String.join(" ", faker.lorem().sentences(Math.clamp(args.integer(0, 3), 1, 50))));
    put(
        "lorem.slug",
        (faker, args) ->
            String.join("-", faker.lorem().words(Math.max(1, args.integer(0, 3))))
                .toLowerCase(Locale.ROOT));
    put("word.noun", (faker, args) -> faker.word().noun());
    put("word.adjective", (faker, args) -> faker.word().adjective());
    put("word.verb", (faker, args) -> faker.word().verb());

    put(
        "number.int",
        (faker, args) -> {
          long min = Math.round(args.number(0, 1));
          long max = Math.max(min, Math.round(args.number(1, 1000)));
          return faker.number().numberBetween(min, max + 1);
        });
    put("number.float", (faker, args) -> decimal(faker, args, 0, 1000, 2));
    put(
        "datatype.boolean",
        (faker, args) -> faker.random().nextDouble() < Math.clamp(args.number(0, 0.5), 0, 1));

    put("date.recent", (faker, args) -> past(faker, args.number(0, 30)));
    put("date.soon", (faker, args) -> future(faker, args.number(0, 30)));
    put("date.past", (faker, args) -> past(faker, args.number(0, 1) * 365));
    put("date.future", (faker, args) -> future(faker, args.number(0, 1) * 365));
    put("date.anytime", (faker, args) -> past(faker, 365 * 30));

    put("string.uuid", (faker, args) -> faker.internet().uuid());
    put(
        "string.alphanumeric",
        (faker, args) ->
            faker.regexify("[A-Za-z0-9]{" + Math.clamp(args.integer(0, 8), 1, 256) + "}"));
    put(
        "string.numeric",
        (faker, args) -> faker.number().digits(Math.clamp(args.integer(0, 6), 1, 256)));
    put("helpers.fromRegExp", (faker, args) -> faker.regexify(args.text(0, "[A-Z]{3}-[0-9]{4}")));

    put(
        "image.avatar",
        (faker, args) ->
            "https://avatars.githubusercontent.com/u/"
                + faker.number().numberBetween(1, 99_999_999));
    put(
        "image.url",
        (faker, args) ->
            "https://picsum.photos/seed/"
                + faker.regexify("[a-z0-9]{8}")
                + "/"
                + Math.clamp(args.integer(0, 640), 1, 5000)
                + "/"
                + Math.clamp(args.integer(1, 480), 1, 5000));
    put("color.human", (faker, args) -> faker.color().name());
    put("color.rgb", (faker, args) -> faker.color().hex().toLowerCase(Locale.ROOT));

    put("animal.type", (faker, args) -> faker.animal().name());
    put("food.dish", (faker, args) -> faker.food().dish());
    put("vehicle.vehicle", (faker, args) -> faker.vehicle().makeAndModel());

    // A stream's moving values, at a random moment of their wave or walk.
    put(
        "stream.wave",
        (faker, args) -> {
          double swing = args.number(1, 10) * Math.sin(faker.random().nextDouble(0, 2 * Math.PI));
          double noise = args.number(2, 2) * faker.random().nextDouble(-1, 1);
          int every = args.integer(3, 0);
          double spike = every > 0 && faker.random().nextInt(every) == 0 ? args.number(4, 0) : 0;
          return round(args.number(0, 50) + swing + noise + spike, 2);
        });
    put(
        "stream.walk",
        (faker, args) -> {
          double step = args.number(1, 2) * faker.random().nextDouble(-3, 3);
          double noise = args.number(2, 1) * faker.random().nextDouble(-1, 1);
          return round(args.number(0, 100) + step + noise, 2);
        });
    // A source's values: a stream fills them from the source that sends each event.
    put("source.id", (faker, args) -> "item-01");
    put("source.trait", (faker, args) -> "");
    put("source.state", (faker, args) -> 0);
    put("source.status", (faker, args) -> "");
  }

  private Generators() {}

  /** Keys of every generator, in catalog order. */
  static Set<String> keys() {
    return Collections.unmodifiableSet(CALLS.keySet());
  }

  static boolean exists(String key) {
    return CALLS.containsKey(key);
  }

  static Object call(String key, Faker faker, List<?> args) {
    @SuppressWarnings("unchecked")
    List<Object> values = (List<Object>) args;
    return CALLS.get(key).apply(faker, new Args(values));
  }

  private static void put(String key, BiFunction<Faker, Args, Object> call) {
    CALLS.put(key, call);
  }

  private static double decimal(Faker faker, Args args, double min, double max, int decimals) {
    double low = args.number(0, min);
    double high = Math.max(low, args.number(1, max));
    return round(
        faker.random().nextDouble(low, high), Math.clamp(args.integer(2, decimals), 0, 10));
  }

  private static double round(double value, int decimals) {
    return BigDecimal.valueOf(value).setScale(decimals, RoundingMode.HALF_UP).doubleValue();
  }

  private static String past(Faker faker, double days) {
    long seconds = Math.max(1, Math.round(days * DAY_SECONDS));
    return Instant.now()
        .minusSeconds(faker.random().nextLong(seconds))
        .truncatedTo(ChronoUnit.SECONDS)
        .toString();
  }

  private static String future(Faker faker, double days) {
    long seconds = Math.max(1, Math.round(days * DAY_SECONDS));
    return Instant.now()
        .plusSeconds(1 + faker.random().nextLong(seconds))
        .truncatedTo(ChronoUnit.SECONDS)
        .toString();
  }

  private static String capitalize(String text) {
    return text.isEmpty() ? text : Character.toUpperCase(text.charAt(0)) + text.substring(1);
  }
}
