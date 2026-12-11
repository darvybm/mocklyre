package com.darvybm.mockupapi.service;

import com.darvybm.mockupapi.dto.response.StreamReplaySkipped;
import com.darvybm.mockupapi.exception.InvalidFileException;
import com.darvybm.mockupapi.model.enums.StreamReplayFormat;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reads a file of events to play back, as the app's replay-files.ts does: NDJSON, one object per
 * line or {"at", "event"} as recordings are, or CSV with a header row. A key or column "at" or
 * "timestamp" gives each event its time.
 */
final class ReplayFileReader {

  static final int MAX_CHARS = 10 * 1024 * 1024;
  static final int MAX_EVENTS = 50_000;
  static final int SAMPLE = 3;
  static final int SKIPPED_SHOWN = 20;

  private static final List<String> TIME_KEYS = List.of("at", "timestamp");
  private static final Pattern NUMBER_START = Pattern.compile("^-?\\d.*");
  private static final TypeReference<LinkedHashMap<String, Object>> OBJECT =
      new TypeReference<>() {};

  /** One event read, with its time in epoch milliseconds when it has one. */
  record Event(@Nullable Long at, Map<String, Object> event) {}

  record Read(
      StreamReplayFormat format,
      List<Event> events,
      @Nullable Integer durationSeconds,
      List<StreamReplaySkipped> skipped) {}

  private ReplayFileReader() {}

  static Read read(String name, String content, JsonMapper mapper) {
    if (content.length() > MAX_CHARS) {
      throw new InvalidFileException("The file is over 10 MB.");
    }
    List<String> lines = content.lines().toList();
    boolean csv =
        name.toLowerCase(Locale.ROOT).endsWith(".csv") || !content.stripLeading().startsWith("{");
    List<Event> events = new ArrayList<>();
    List<StreamReplaySkipped> skipped = new ArrayList<>();
    if (csv) {
      csv(lines, events, skipped);
    } else {
      ndjson(lines, events, skipped, mapper);
    }
    if (events.isEmpty()) {
      throw new InvalidFileException("No event could be read from the file.");
    }
    if (events.size() > MAX_EVENTS) {
      throw new InvalidFileException("The file has over " + MAX_EVENTS + " events.");
    }
    boolean timed = events.stream().allMatch(event -> event.at() != null);
    Integer duration = null;
    if (timed) {
      long first = events.stream().mapToLong(Event::at).min().orElse(0);
      long last = events.stream().mapToLong(Event::at).max().orElse(0);
      duration = (int) Math.round((last - first) / 1000.0);
    }
    return new Read(
        csv ? StreamReplayFormat.CSV : StreamReplayFormat.NDJSON,
        List.copyOf(events),
        duration,
        skipped.stream().limit(SKIPPED_SHOWN).toList());
  }

  private static void ndjson(
      List<String> lines,
      List<Event> events,
      List<StreamReplaySkipped> skipped,
      JsonMapper mapper) {
    for (int index = 0; index < lines.size(); index++) {
      String line = lines.get(index);
      if (line.isBlank()) {
        continue;
      }
      JsonNode node;
      try {
        node = mapper.readTree(line);
      } catch (JacksonException e) {
        skipped.add(new StreamReplaySkipped(index + 1, "INVALID_JSON"));
        continue;
      }
      if (node == null || !node.isObject()) {
        skipped.add(new StreamReplaySkipped(index + 1, "NOT_AN_OBJECT"));
        continue;
      }
      Map<String, Object> value = mapper.convertValue(node, OBJECT);
      boolean recorded =
          value.get("event") instanceof Map<?, ?> && value.get("at") instanceof String;
      @SuppressWarnings("unchecked")
      Map<String, Object> event = recorded ? (Map<String, Object>) value.get("event") : value;
      events.add(new Event(timeOf(value), event));
      if (events.size() > MAX_EVENTS) {
        return;
      }
    }
  }

  private static void csv(
      List<String> lines, List<Event> events, List<StreamReplaySkipped> skipped) {
    if (lines.isEmpty()) {
      return;
    }
    List<String> names = cells(lines.getFirst());
    for (int index = 1; index < lines.size(); index++) {
      String line = lines.get(index);
      if (line.isBlank()) {
        continue;
      }
      List<String> cells = cells(line);
      if (cells.size() != names.size()) {
        skipped.add(new StreamReplaySkipped(index + 1, "WRONG_COLUMNS"));
        continue;
      }
      Map<String, Object> event = new LinkedHashMap<>();
      for (int column = 0; column < names.size(); column++) {
        event.put(names.get(column), cellValue(cells.get(column)));
      }
      events.add(new Event(timeOf(event), event));
      if (events.size() > MAX_EVENTS) {
        return;
      }
    }
  }

  /** The time an event carries in "at" or "timestamp", as epoch milliseconds. */
  private static @Nullable Long timeOf(Map<String, Object> event) {
    for (String key : TIME_KEYS) {
      Object value = event.get(key);
      if (value instanceof Number || value instanceof String) {
        Long time = com.darvybm.mockupapi.stream.StreamTimes.epochMillis(value);
        if (time != null) {
          return time;
        }
      }
    }
    return null;
  }

  /** A cell as the type it reads as: a number, true or false, null when empty, else text. */
  private static @Nullable Object cellValue(String cell) {
    if (cell.isEmpty()) {
      return null;
    }
    if (cell.equals("true") || cell.equals("false")) {
      return Boolean.parseBoolean(cell);
    }
    if (NUMBER_START.matcher(cell).matches()) {
      try {
        double number = Double.parseDouble(cell);
        if (Double.isFinite(number)) {
          return number == Math.rint(number) && Math.abs(number) < 1e15 && !cell.contains(".")
              ? (Object) (long) number
              : number;
        }
      } catch (NumberFormatException ignored) {
        // Text that starts like a number, such as an id or a date.
      }
    }
    return cell;
  }

  /** Splits a CSV line into cells, with "quoted, cells" and "" for a quote inside one. */
  private static List<String> cells(String line) {
    List<String> cells = new ArrayList<>();
    StringBuilder cell = new StringBuilder();
    boolean quoted = false;
    for (int index = 0; index < line.length(); index++) {
      char c = line.charAt(index);
      if (quoted) {
        if (c == '"' && index + 1 < line.length() && line.charAt(index + 1) == '"') {
          cell.append('"');
          index++;
        } else if (c == '"') {
          quoted = false;
        } else {
          cell.append(c);
        }
      } else if (c == '"') {
        quoted = true;
      } else if (c == ',') {
        cells.add(cell.toString().strip());
        cell.setLength(0);
      } else {
        cell.append(c);
      }
    }
    cells.add(cell.toString().strip());
    return cells;
  }
}
