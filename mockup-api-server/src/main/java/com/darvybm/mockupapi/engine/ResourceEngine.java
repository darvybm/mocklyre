package com.darvybm.mockupapi.engine;

import com.darvybm.mockupapi.dto.request.ResourceFieldDto;
import com.darvybm.mockupapi.engine.Resolution.ResourceCall;
import com.darvybm.mockupapi.model.entity.MockRecord;
import com.darvybm.mockupapi.model.entity.MockResource;
import com.darvybm.mockupapi.model.entity.ProjectSettings;
import com.darvybm.mockupapi.model.enums.FieldType;
import com.darvybm.mockupapi.repository.MockResourceRepository;
import com.darvybm.mockupapi.repository.ProjectRepository;
import com.darvybm.mockupapi.service.ResourceData;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * The CRUD routes of resources on a project's mock API, shaped by the project's contract:
 * pagination style, list envelope, property naming and error format.
 *
 * <ul>
 *   <li>List: paging ({@code page}/{@code size}, {@code offset}/{@code limit} or {@code
 *       cursor}/{@code limit}), {@code sort=field,desc}, {@code q} (text in any value), equality
 *       filters by field ({@code ?status=active}) and {@code expand} to embed related records.
 *   <li>Get, create, replace (PUT), update (PATCH) and delete, with the values checked against the
 *       fields: types, required fields, unique values and references to existing records.
 * </ul>
 */
@Component
@RequiredArgsConstructor
public class ResourceEngine {

  /** Most levels {@code expand} follows: {@code trainer.region.country}. */
  static final int MAX_EXPAND_DEPTH = 3;

  private static final Set<String> LIST_PARAMS =
      Set.of("page", "size", "offset", "limit", "cursor", "sort", "q", "expand");

  private static final List<Consumer<String>> DATE_PARSERS =
      List.of(Instant::parse, OffsetDateTime::parse, LocalDateTime::parse, LocalDate::parse);

  private final MockResourceRepository resources;
  private final ProjectRepository projects;
  private final ResourceData data;
  private final EngineErrors errors;
  private final JsonMapper jsonMapper;

  /** A request the client got wrong: answered with this status and message. */
  private static final class Refused extends RuntimeException {
    private final int status;

    Refused(int status, String message) {
      super(message, null, false, false);
      this.status = status;
    }
  }

  /** What every operation needs to know about the resource and the project. */
  private record Call(
      MockResource resource,
      List<ResourceFieldDto> fields,
      ProjectSettings settings,
      WireNames names,
      UUID dataset) {

    String idField() {
      return resource.getIdField();
    }

    Optional<ResourceFieldDto> field(String name) {
      return fields.stream().filter(field -> field.name().equals(name)).findFirst();
    }

    List<String> fieldNames() {
      return fields.stream().map(ResourceFieldDto::name).toList();
    }
  }

  @Transactional
  public EngineResponse handle(ResourceCall call, IncomingRequest request, String instance) {
    ProjectSettings settings =
        projects.findById(call.project().projectId()).orElseThrow().getSettings();
    MockResource resource = resources.findById(call.resourceId()).orElse(null);
    if (resource == null) {
      return errors.error(
          404, "No endpoint matches this path", settings.getErrorFormat(), instance);
    }
    Call context =
        new Call(
            resource,
            data.fields(resource),
            settings,
            new WireNames(settings.getNamingConvention()),
            call.dataset());
    try {
      return switch (call.operation()) {
        case LIST -> list(context, request);
        case GET -> get(context, key(call), request);
        case CREATE -> create(context, request);
        case REPLACE -> replace(context, key(call), request);
        case UPDATE -> update(context, key(call), request);
        case DELETE -> delete(context, key(call));
      };
    } catch (Refused refused) {
      return errors.error(
          refused.status, refused.getMessage(), settings.getErrorFormat(), instance);
    }
  }

  private static String key(ResourceCall call) {
    return Objects.requireNonNull(call.recordKey());
  }

  // ---------------------------------------------------------------- list

  private EngineResponse list(Call call, IncomingRequest request) {
    Map<String, List<String>> query = request.query();
    List<Map<String, Object>> matching =
        new ArrayList<>(data.records(call.resource(), call.dataset()));

    String term = first(query, "q");
    if (term != null && !term.isBlank()) {
      String wanted = normalize(term.strip());
      matching.removeIf(record -> !normalize(data.write(record)).contains(wanted));
    }
    for (Map.Entry<String, List<String>> filter : query.entrySet()) {
      if (LIST_PARAMS.contains(filter.getKey())) {
        continue;
      }
      String name = call.names().fromWire(filter.getKey(), call.fieldNames());
      if (call.field(name).isEmpty()) {
        continue;
      }
      Set<String> values =
          filter.getValue().stream()
              .map(value -> value.toLowerCase(Locale.ROOT))
              .collect(Collectors.toSet());
      matching.removeIf(record ->
          !values.contains(ResourceData.keyOf(record.get(name)).toLowerCase(Locale.ROOT)));
    }
    List<String> sorts = query.getOrDefault("sort", List.of());
    if (!sorts.isEmpty()) {
      matching.sort(comparator(call, sorts));
    }
    List<String> expand = expandPaths(call, first(query, "expand"));

    int total = matching.size();
    int defaultSize = call.resource().getDefaultPageSize();
    int maxSize = call.resource().getMaxPageSize();
    Map<String, Object> meta = new LinkedHashMap<>();
    HttpHeaders headers = new HttpHeaders();
    int from;
    int size;
    switch (call.settings().getPaginationStyle()) {
      case OFFSET -> {
        from = number(query, "offset", 0, 0);
        size = Math.min(number(query, "limit", defaultSize, 1), maxSize);
        meta.put("offset", from);
        meta.put("limit", size);
        meta.put("total", total);
        headers.set("X-Total-Count", String.valueOf(total));
      }
      case CURSOR -> {
        from = cursor(first(query, "cursor"));
        size = Math.min(number(query, "limit", defaultSize, 1), maxSize);
        String next = from + size < total ? encodeCursor(from + size) : null;
        meta.put("nextCursor", next);
        meta.put("limit", size);
        if (next != null) {
          headers.set("X-Next-Cursor", next);
        }
      }
      default -> {
        int page = number(query, "page", 1, 1);
        size = Math.min(number(query, "size", defaultSize, 1), maxSize);
        from = (int) Math.min((long) (page - 1) * size, Integer.MAX_VALUE);
        meta.put("page", page);
        meta.put("size", size);
        meta.put("totalElements", total);
        meta.put("totalPages", (total + size - 1) / size);
        headers.set("X-Total-Count", String.valueOf(total));
      }
    }
    int start = Math.min(from, total);
    List<Object> page = new ArrayList<>();
    for (Map<String, Object> record : matching.subList(start, Math.min(start + size, total))) {
      page.add(call.names().out(expanded(call, record, expand)));
    }
    Object body =
        switch (call.settings().getResponseEnvelope()) {
          case DATA_META -> {
            Map<String, Object> envelope = new LinkedHashMap<>();
            envelope.put("data", page);
            envelope.put("meta", call.names().out(meta));
            yield envelope;
          }
          case NONE -> page;
        };
    return json(200, body, headers);
  }

  private static Comparator<Map<String, Object>> comparator(Call call, List<String> sorts) {
    Comparator<Map<String, Object>> comparator = null;
    for (String sort : sorts) {
      for (String part : sort.split(";")) {
        if (part.isBlank()) {
          continue;
        }
        String[] pieces = part.split(",");
        String sent = pieces[0].strip();
        String name = call.names().fromWire(sent, call.fieldNames());
        if (call.field(name).isEmpty()) {
          throw new Refused(400, "Cannot sort by '" + sent + "': it is not a field");
        }
        boolean descending = pieces.length > 1 && "desc".equalsIgnoreCase(pieces[1].strip());
        Comparator<Map<String, Object>> next =
            Comparator.comparing(record -> record.get(name), ResourceEngine::compareValues);
        if (descending) {
          next = next.reversed();
        }
        comparator = comparator == null ? next : comparator.thenComparing(next);
      }
    }
    return comparator == null ? (a, b) -> 0 : comparator;
  }

  /** Numbers by value, text without case, booleans false first; empty values last. */
  private static int compareValues(@Nullable Object a, @Nullable Object b) {
    if (a == null || b == null) {
      if (a == b) {
        return 0;
      }
      return a == null ? 1 : -1;
    }
    if (a instanceof Number x && b instanceof Number y) {
      return Double.compare(x.doubleValue(), y.doubleValue());
    }
    if (a instanceof Boolean x && b instanceof Boolean y) {
      return Boolean.compare(x, y);
    }
    return String.valueOf(a).compareToIgnoreCase(String.valueOf(b));
  }

  private static int number(Map<String, List<String>> query, String name, int fallback, int min) {
    String value = first(query, name);
    if (value == null || value.isBlank()) {
      return fallback;
    }
    int parsed;
    try {
      parsed = Integer.parseInt(value.strip());
    } catch (NumberFormatException e) {
      throw new Refused(400, name + " must be a whole number");
    }
    if (parsed < min) {
      throw new Refused(400, name + " must be at least " + min);
    }
    return parsed;
  }

  private int cursor(@Nullable String cursor) {
    if (cursor == null || cursor.isBlank()) {
      return 0;
    }
    try {
      String json =
          new String(Base64.getUrlDecoder().decode(cursor.strip()), StandardCharsets.UTF_8);
      Object offset = jsonMapper.readValue(json, Map.class).get("offset");
      if (offset instanceof Number number && number.intValue() >= 0) {
        return number.intValue();
      }
    } catch (IllegalArgumentException | JacksonException e) {
      // Refused below.
    }
    throw new Refused(400, "The cursor is not valid; use the one the previous page returned");
  }

  private static String encodeCursor(int offset) {
    return Base64.getUrlEncoder()
        .withoutPadding()
        .encodeToString(("{\"offset\":" + offset + "}").getBytes(StandardCharsets.UTF_8));
  }

  // ---------------------------------------------------------------- expand

  /** The dotted paths of {@code expand}, checked: each step must be a field that points. */
  private List<String> expandPaths(Call call, @Nullable String expand) {
    if (expand == null || expand.isBlank()) {
      return List.of();
    }
    List<String> paths = new ArrayList<>();
    for (String raw : expand.split(",")) {
      String path = raw.strip();
      if (path.isEmpty()) {
        continue;
      }
      String[] steps = path.split("\\.");
      if (steps.length > MAX_EXPAND_DEPTH) {
        throw new Refused(400, "expand follows at most " + MAX_EXPAND_DEPTH + " levels: " + path);
      }
      List<ResourceFieldDto> fields = call.fields();
      List<String> stored = new ArrayList<>();
      for (String step : steps) {
        String name =
            call.names().fromWire(step, fields.stream().map(ResourceFieldDto::name).toList());
        String target =
            fields.stream()
                .filter(candidate -> candidate.name().equals(name))
                .findFirst()
                .map(ResourceEngine::reference)
                .orElse(null);
        if (target == null) {
          throw new Refused(
              400, "Cannot expand '" + step + "': it is not a field that points to a resource");
        }
        stored.add(name);
        fields =
            resources
                .findByProjectIdAndBasePath(call.resource().getProjectId(), target)
                .map(data::fields)
                .orElse(List.of());
      }
      paths.add(String.join(".", stored));
    }
    return paths;
  }

  private static @Nullable String reference(ResourceFieldDto field) {
    if (field.references() != null) {
      return field.references();
    }
    return field.type() == FieldType.ARRAY && field.items() != null
        ? field.items().references()
        : null;
  }

  /** The record with the related records of the paths in place of their ids. */
  private Map<String, Object> expanded(Call call, Map<String, Object> record, List<String> paths) {
    if (paths.isEmpty()) {
      return record;
    }
    Map<String, Object> copy = new LinkedHashMap<>(record);
    Map<String, Map<String, Map<String, Object>>> cache = new HashMap<>();
    for (String path : paths) {
      embed(
          call.resource().getProjectId(),
          call.dataset(),
          call.fields(),
          copy,
          List.of(path.split("\\.")),
          cache);
    }
    return copy;
  }

  private void embed(
      UUID projectId,
      UUID dataset,
      List<ResourceFieldDto> fields,
      Map<String, Object> record,
      List<String> steps,
      Map<String, Map<String, Map<String, Object>>> cache) {
    String name = steps.getFirst();
    String target =
        fields.stream()
            .filter(candidate -> candidate.name().equals(name))
            .findFirst()
            .map(ResourceEngine::reference)
            .orElse(null);
    if (target == null) {
      return;
    }
    Optional<MockResource> related = resources.findByProjectIdAndBasePath(projectId, target);
    if (related.isEmpty()) {
      return;
    }
    MockResource relatedResource = related.get();
    Map<String, Map<String, Object>> byKey =
        cache.computeIfAbsent(
            target,
            key -> {
              Map<String, Map<String, Object>> map = new HashMap<>();
              data.records(relatedResource, dataset)
                  .forEach(found -> map.put(ResourceData.keyOf(relatedResource, found), found));
              return map;
            });
    List<ResourceFieldDto> relatedFields = data.fields(relatedResource);
    List<String> rest = steps.subList(1, steps.size());
    Object value = record.get(name);
    if (value instanceof List<?> ids) {
      List<Object> embedded = new ArrayList<>();
      for (Object id : ids) {
        embedded.add(resolve(projectId, dataset, relatedFields, byKey, id, rest, cache));
      }
      record.put(name, embedded);
    } else if (value != null) {
      record.put(name, resolve(projectId, dataset, relatedFields, byKey, value, rest, cache));
    }
  }

  private @Nullable Object resolve(
      UUID projectId,
      UUID dataset,
      List<ResourceFieldDto> fields,
      Map<String, Map<String, Object>> byKey,
      @Nullable Object id,
      List<String> rest,
      Map<String, Map<String, Map<String, Object>>> cache) {
    if (id instanceof Map<?, ?> already) {
      return already;
    }
    Map<String, Object> found = byKey.get(ResourceData.keyOf(id));
    if (found == null) {
      return null;
    }
    Map<String, Object> copy = new LinkedHashMap<>(found);
    if (!rest.isEmpty()) {
      embed(projectId, dataset, fields, copy, rest, cache);
    }
    return copy;
  }

  // ---------------------------------------------------------------- one record

  private EngineResponse get(Call call, String key, IncomingRequest request) {
    MockRecord row = row(call, key);
    List<String> expand = expandPaths(call, first(request.query(), "expand"));
    return json(200, call.names().out(expanded(call, data.read(row), expand)), new HttpHeaders());
  }

  private EngineResponse create(Call call, IncomingRequest request) {
    Map<String, Object> body = body(call, request);
    if (data.count(call.resource(), call.dataset()) >= MockResource.MAX_RECORDS) {
      throw new Refused(
          409, "This resource is full: it keeps at most " + MockResource.MAX_RECORDS + " records");
    }
    if (body.get(call.idField()) == null) {
      body.put(call.idField(), nextId(call));
    }
    Map<String, Object> record = complete(call, body);
    String key = ResourceData.keyOf(call.resource(), record);
    if (data.exists(call.resource(), call.dataset(), key)) {
      throw new Refused(409, "A record with " + call.idField() + " " + key + " already exists");
    }
    checkUnique(call, record, null);
    data.addLast(call.resource(), call.dataset(), record);
    HttpHeaders headers = new HttpHeaders();
    headers.set(HttpHeaders.LOCATION, call.resource().getBasePath() + "/" + key);
    return json(201, call.names().out(record), headers);
  }

  private EngineResponse replace(Call call, String key, IncomingRequest request) {
    MockRecord row = row(call, key);
    Map<String, Object> body = body(call, request);
    Object sent = body.get(call.idField());
    if (sent != null && !ResourceData.keyOf(sent).equals(key)) {
      throw new Refused(400, call.idField() + " in the body does not match the one in the URL");
    }
    body.put(call.idField(), data.read(row).get(call.idField()));
    Map<String, Object> record = complete(call, body);
    checkUnique(call, record, key);
    data.update(call.resource(), row, record);
    return json(200, call.names().out(record), new HttpHeaders());
  }

  private EngineResponse update(Call call, String key, IncomingRequest request) {
    MockRecord row = row(call, key);
    Map<String, Object> body = body(call, request);
    Map<String, Object> record = data.read(row);
    Object id = record.get(call.idField());
    Object sent = body.remove(call.idField());
    if (sent != null && !ResourceData.keyOf(sent).equals(key)) {
      throw new Refused(400, call.idField() + " cannot change");
    }
    List<String> problems = new ArrayList<>();
    body.forEach((name, value) ->
        call.field(name).ifPresent(field -> check(call, field, value, name, problems)));
    refuseIf(problems);
    record.putAll(body);
    record.put(call.idField(), id);
    checkUnique(call, record, key);
    data.update(call.resource(), row, record);
    return json(200, call.names().out(record), new HttpHeaders());
  }

  private EngineResponse delete(Call call, String key) {
    data.delete(call.resource(), row(call, key));
    return new EngineResponse(204, new HttpHeaders(), new byte[0]);
  }

  private MockRecord row(Call call, String key) {
    return data.row(call.resource(), call.dataset(), key)
        .orElseThrow(
            () -> new Refused(404, "No record with " + call.idField() + " " + key + " exists"));
  }

  /** The body as a record with stored property names; refused unless it is a JSON object. */
  private Map<String, Object> body(Call call, IncomingRequest request) {
    if (request.body() == null || request.body().isBlank()) {
      throw new Refused(400, "The request needs a JSON object as its body");
    }
    Object parsed;
    try {
      parsed = jsonMapper.readValue(request.body(), Object.class);
    } catch (JacksonException e) {
      throw new Refused(400, "The body is not valid JSON");
    }
    if (!(parsed instanceof Map<?, ?> map)) {
      throw new Refused(400, "The body must be a JSON object");
    }
    return inbound(call.names(), call.fields(), map);
  }

  /** Property names back to the stored ones, at any depth; unknown properties are dropped. */
  private static Map<String, Object> inbound(
      WireNames names, List<ResourceFieldDto> fields, Map<?, ?> sent) {
    Map<String, Object> record = new LinkedHashMap<>();
    List<String> known = fields.stream().map(ResourceFieldDto::name).toList();
    sent.forEach((key, value) -> {
      String name = names.fromWire(String.valueOf(key), known);
      fields.stream()
          .filter(field -> field.name().equals(name))
          .findFirst()
          .ifPresent(field -> record.put(name, inboundValue(names, field, value)));
    });
    return record;
  }

  private static @Nullable Object inboundValue(
      WireNames names, ResourceFieldDto field, @Nullable Object value) {
    if (field.type() == FieldType.OBJECT
        && field.fields() != null
        && value instanceof Map<?, ?> map) {
      return inbound(names, field.fields(), map);
    }
    ResourceFieldDto item = field.items();
    if (field.type() == FieldType.ARRAY && item != null && value instanceof List<?> list) {
      List<Object> items = new ArrayList<>(list.size());
      list.forEach(each -> items.add(inboundValue(names, item, each)));
      return items;
    }
    return value;
  }

  /** Every field in order, the missing optional ones as null; refused if a value is wrong. */
  private Map<String, Object> complete(Call call, Map<String, Object> body) {
    List<String> problems = new ArrayList<>();
    Map<String, Object> record = new LinkedHashMap<>();
    for (ResourceFieldDto field : call.fields()) {
      Object value = body.get(field.name());
      check(call, field, value, field.name(), problems);
      record.put(field.name(), value);
    }
    refuseIf(problems);
    return record;
  }

  private static void refuseIf(List<String> problems) {
    if (!problems.isEmpty()) {
      throw new Refused(400, String.join("; ", problems));
    }
  }

  /** Adds what is wrong with a value for a field: missing, its type, the record it points to. */
  private void check(
      Call call,
      ResourceFieldDto field,
      @Nullable Object value,
      String path,
      List<String> problems) {
    if (value == null) {
      if (field.required()) {
        problems.add(path + " is required");
      }
      return;
    }
    String expected = typeProblem(field.type(), value);
    if (expected != null) {
      problems.add(path + " must be " + expected);
      return;
    }
    if (field.type() == FieldType.OBJECT && field.fields() != null) {
      Map<?, ?> map = (Map<?, ?>) value;
      for (ResourceFieldDto child : field.fields()) {
        check(call, child, map.get(child.name()), path + "." + child.name(), problems);
      }
    }
    if (field.type() == FieldType.ARRAY && field.items() != null) {
      List<?> list = (List<?>) value;
      for (int i = 0; i < list.size(); i++) {
        check(call, field.items(), list.get(i), path + "[" + i + "]", problems);
      }
    }
    if (field.references() != null && !pointsToExisting(call, field.references(), value)) {
      problems.add(
          path + ": no " + field.references() + " record has the id " + ResourceData.keyOf(value));
    }
  }

  private boolean pointsToExisting(Call call, String basePath, Object id) {
    return resources
        .findByProjectIdAndBasePath(call.resource().getProjectId(), basePath)
        .map(target -> data.exists(target, call.dataset(), ResourceData.keyOf(id)))
        .orElse(true);
  }

  /** What the value should be for the type, or null when it is right. */
  private static @Nullable String typeProblem(FieldType type, Object value) {
    boolean fits =
        switch (type) {
          case STRING -> value instanceof String;
          case INTEGER -> isWhole(value);
          case NUMBER -> value instanceof Number;
          case BOOLEAN -> value instanceof Boolean;
          case DATE -> value instanceof String text && isDate(text);
          case UUID -> value instanceof String text && isUuid(text);
          case OBJECT -> value instanceof Map;
          case ARRAY -> value instanceof List;
        };
    if (fits) {
      return null;
    }
    return switch (type) {
      case STRING -> "text";
      case INTEGER -> "a whole number";
      case NUMBER -> "a number";
      case BOOLEAN -> "true or false";
      case DATE -> "a date such as 2026-12-07 or 2026-12-07T10:30:00Z";
      case UUID -> "a UUID";
      case OBJECT -> "an object";
      case ARRAY -> "a list";
    };
  }

  private static boolean isWhole(Object value) {
    return switch (value) {
      case Integer i -> true;
      case Long l -> true;
      case BigInteger b -> true;
      case Number n -> n.doubleValue() == Math.rint(n.doubleValue());
      default -> false;
    };
  }

  private static boolean isDate(String text) {
    for (Consumer<String> parser : DATE_PARSERS) {
      try {
        parser.accept(text);
        return true;
      } catch (DateTimeParseException e) {
        // Try the next format.
      }
    }
    return false;
  }

  private static boolean isUuid(String text) {
    try {
      UUID.fromString(text);
      return text.length() == 36;
    } catch (IllegalArgumentException e) {
      return false;
    }
  }

  /** Refuses a value of a unique field that another record already has. */
  private void checkUnique(Call call, Map<String, Object> record, @Nullable String ownKey) {
    List<ResourceFieldDto> unique =
        call.fields().stream()
            .filter(field -> field.unique() && !field.name().equals(call.idField()))
            .filter(field -> record.get(field.name()) != null)
            .toList();
    if (unique.isEmpty()) {
      return;
    }
    for (Map<String, Object> other : data.records(call.resource(), call.dataset())) {
      if (ResourceData.keyOf(call.resource(), other).equals(ownKey)) {
        continue;
      }
      for (ResourceFieldDto field : unique) {
        String value = ResourceData.keyOf(record.get(field.name()));
        if (value.equals(ResourceData.keyOf(other.get(field.name())))) {
          throw new Refused(409, "Another record already has " + field.name() + " " + value);
        }
      }
    }
  }

  private Object nextId(Call call) {
    FieldType type =
        call.field(call.idField()).map(ResourceFieldDto::type).orElse(FieldType.STRING);
    if (type != FieldType.INTEGER) {
      return UUID.randomUUID().toString();
    }
    long max = 0;
    for (String key : data.keys(call.resource(), call.dataset())) {
      try {
        max = Math.max(max, Long.parseLong(key));
      } catch (NumberFormatException e) {
        // Not a number: it does not count.
      }
    }
    return max + 1;
  }

  // ---------------------------------------------------------------- helpers

  private EngineResponse json(int status, @Nullable Object body, HttpHeaders headers) {
    headers.setContentType(MediaType.APPLICATION_JSON);
    return new EngineResponse(status, headers, jsonMapper.writeValueAsBytes(body));
  }

  private static @Nullable String first(Map<String, List<String>> query, String name) {
    List<String> values = query.get(name);
    return values == null || values.isEmpty() ? null : values.getFirst();
  }

  private static String normalize(String text) {
    return Normalizer.normalize(text, Normalizer.Form.NFD)
        .replaceAll("\\p{M}", "")
        .toLowerCase(Locale.ROOT);
  }
}
