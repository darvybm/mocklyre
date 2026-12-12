package com.darvybm.mockupapi.connector;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * Events in InfluxDB's line protocol: the measurement, then each value as a field (whole numbers
 * with "i", text quoted, objects and lists as their JSON text), then the time in milliseconds.
 */
final class InfluxLines {

  private InfluxLines() {}

  static String of(String measurement, List<Map<String, Object>> events, long millis) {
    StringBuilder out = new StringBuilder();
    for (Map<String, Object> event : events) {
      List<String> fields = new ArrayList<>();
      event.forEach((key, value) -> {
        String field = field(value);
        if (field != null) {
          fields.add(escapeKey(key) + "=" + field);
        }
      });
      if (fields.isEmpty()) {
        continue;
      }
      out.append(escapeMeasurement(measurement))
          .append(' ')
          .append(String.join(",", fields))
          .append(' ')
          .append(millis)
          .append('\n');
    }
    return out.toString();
  }

  private static String field(Object value) {
    return switch (value) {
      case null -> null;
      case Boolean b -> b.toString();
      case Integer i -> i + "i";
      case Long l -> l + "i";
      case Short s -> s + "i";
      case Number n -> {
        double number = n.doubleValue();
        yield Double.isFinite(number) ? String.valueOf(number) : null;
      }
      case Map<?, ?> map -> quoted(json(map));
      case Collection<?> list -> quoted(json(list));
      default -> quoted(String.valueOf(value));
    };
  }

  private static String json(Object value) {
    return tools.jackson.databind.json.JsonMapper.shared().writeValueAsString(value);
  }

  private static String quoted(String text) {
    return '"' + text.replace("\\", "\\\\").replace("\"", "\\\"") + '"';
  }

  private static String escapeKey(String key) {
    return key.replace(",", "\\,").replace("=", "\\=").replace(" ", "\\ ");
  }

  private static String escapeMeasurement(String name) {
    return name.replace(",", "\\,").replace(" ", "\\ ");
  }
}
