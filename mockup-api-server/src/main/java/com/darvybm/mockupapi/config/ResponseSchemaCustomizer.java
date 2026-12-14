package com.darvybm.mockupapi.config;

import com.darvybm.mockupapi.dto.request.ProfileUpdateRequest;
import com.darvybm.mockupapi.dto.response.UserResponse;
import com.darvybm.mockupapi.dto.scenario.ScenarioNetwork;
import com.darvybm.mockupapi.dto.stream.StreamEmitter;
import com.darvybm.mockupapi.dto.webhook.WebhookTrigger;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.media.Schema;
import java.lang.reflect.RecordComponent;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import org.jspecify.annotations.Nullable;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.AssignableTypeFilter;
import org.springframework.stereotype.Component;
import org.springframework.util.ClassUtils;

/**
 * Describes response bodies exactly. Response DTOs always serialize every field, so each one is
 * listed as required; fields annotated {@link Nullable} may hold {@code null} and are published
 * with the {@code null} type. Without this, every response field would look optional to clients
 * that generate code from the document.
 *
 * <p>Request DTOs keep the required fields their validation annotations give them; only their
 * {@link Nullable} fields get the {@code null} type, so clients may send {@code null} explicitly.
 */
@Component
public class ResponseSchemaCustomizer implements OpenApiCustomizer {

  private static final String NULL_TYPE = "null";

  /**
   * Response records by the name of their OpenAPI schema (their simple name unless {@code @Schema}
   * names it); with them the parts of a stream's definition and of a webhook, which responses
   * return whole and requests send whole.
   */
  private final Map<String, Class<?>> responseTypes =
      findRecords(
          UserResponse.class.getPackageName(),
          StreamEmitter.class.getPackageName(),
          WebhookTrigger.class.getPackageName(),
          ScenarioNetwork.class.getPackageName());

  /** Request records by simple name. */
  private final Map<String, Class<?>> requestTypes =
      findRecords(ProfileUpdateRequest.class.getPackageName());

  @Override
  public void customise(OpenAPI openApi) {
    if (openApi.getComponents() == null || openApi.getComponents().getSchemas() == null) {
      return;
    }
    openApi
        .getComponents()
        .getSchemas()
        .forEach((name, schema) -> {
          integerEnums(schema);
          unionOnly(schema);
          responseType(name).ifPresent(type -> describe(schema, type));
          Class<?> request = requestTypes.get(name);
          if (request != null) {
            allowNullWhereNullable(schema, request);
          }
        });
  }

  /**
   * Whole numbers limited to some values ({@code @Schema(allowableValues = ...)} on an int) come
   * out as text; they are numbers, as 1 | 2 | 10.
   */
  @SuppressWarnings({"unchecked", "rawtypes"})
  private static void integerEnums(Schema<?> schema) {
    Map<String, Schema> properties = schema.getProperties();
    if (properties == null) {
      return;
    }
    for (Schema property : properties.values()) {
      boolean integer =
          "integer".equals(property.getType())
              || (property.getTypes() != null && property.getTypes().contains("integer"));
      List<?> values = property.getEnum();
      if (integer && values != null && values.stream().allMatch(String.class::isInstance)) {
        List<Object> numbers = new ArrayList<>();
        values.forEach(value -> numbers.add(Integer.valueOf((String) value)));
        property.setEnum(null);
        numbers.forEach(property::addEnumItemObject);
      }
    }
  }

  /**
   * A union named by a property each variant fixes, such as a trigger's {@code kind}, is its
   * variants alone: without a mapping, the discriminator would make clients expect the variants'
   * schema names in that property.
   */
  private static void unionOnly(Schema<?> schema) {
    if (schema.getOneOf() != null
        && schema.getDiscriminator() != null
        && (schema.getDiscriminator().getMapping() == null
            || schema.getDiscriminator().getMapping().isEmpty())) {
      schema.setDiscriminator(null);
      schema.setProperties(null);
      schema.setRequired(null);
    }
  }

  private static void allowNullWhereNullable(Schema<?> schema, Class<?> type) {
    Map<String, Schema> properties = schema.getProperties();
    if (properties == null) {
      return;
    }
    for (RecordComponent component : type.getRecordComponents()) {
      String name = wireName(component);
      Schema<?> property = properties.get(name);
      if (property != null && component.getAnnotatedType().isAnnotationPresent(Nullable.class)) {
        properties.put(name, allowNull(property));
      }
    }
  }

  private Optional<Class<?>> responseType(String schemaName) {
    Class<?> exact = responseTypes.get(schemaName);
    if (exact != null) {
      return Optional.of(exact);
    }
    // Generic records get their type argument appended: PageResponse<UserResponse> becomes
    // "PageResponseUserResponse".
    return responseTypes.entrySet().stream()
        .filter(entry -> entry.getValue().getTypeParameters().length > 0)
        .filter(entry -> schemaName.startsWith(entry.getKey()))
        .<Class<?>>map(Map.Entry::getValue)
        .findFirst();
  }

  private static void describe(Schema<?> schema, Class<?> type) {
    Map<String, Schema> properties = schema.getProperties();
    if (properties == null) {
      return;
    }
    List<String> required = new ArrayList<>();
    for (RecordComponent component : type.getRecordComponents()) {
      String name = wireName(component);
      Schema<?> property = properties.get(name);
      if (property == null) {
        continue;
      }
      if (!optional(component)) {
        required.add(name);
      }
      if (component.getAnnotatedType().isAnnotationPresent(Nullable.class)) {
        properties.put(name, allowNull(property));
      }
    }
    schema.setRequired(required);
  }

  /**
   * OpenAPI 3.1 expresses nullability as an extra {@code null} type. A reference to another schema
   * cannot take a type of its own, so it becomes "that schema or null".
   */
  /** Whether a field may be left out: its schema says so, as for optional parts of a request. */
  private static boolean optional(RecordComponent component) {
    io.swagger.v3.oas.annotations.media.Schema annotation =
        component.getAccessor().getAnnotation(io.swagger.v3.oas.annotations.media.Schema.class);
    return annotation != null
        && annotation.requiredMode()
            == io.swagger.v3.oas.annotations.media.Schema.RequiredMode.NOT_REQUIRED;
  }

  private static Schema<?> allowNull(Schema<?> property) {
    if (property.get$ref() != null) {
      Schema<Object> nullable = new Schema<>();
      nullable.setDescription(property.getDescription());
      nullable.setOneOf(List.of(new Schema<>().$ref(property.get$ref()), nullSchema()));
      return nullable;
    }
    if (property.getTypes() == null && property.getType() == null) {
      // Without a type it takes any value, null included.
      return property;
    }
    Set<String> types = new LinkedHashSet<>();
    if (property.getTypes() != null) {
      types.addAll(property.getTypes());
    } else if (property.getType() != null) {
      types.add(property.getType());
    }
    types.add(NULL_TYPE);
    property.setTypes(types);
    return property;
  }

  /** The name a component is written with: its own, unless {@code @JsonProperty} renames it. */
  private static String wireName(RecordComponent component) {
    JsonProperty renamed = component.getAnnotation(JsonProperty.class);
    if (renamed == null && component.getAccessor() != null) {
      renamed = component.getAccessor().getAnnotation(JsonProperty.class);
    }
    return renamed != null && !renamed.value().isEmpty() ? renamed.value() : component.getName();
  }

  private static Schema<?> nullSchema() {
    Schema<Object> schema = new Schema<>();
    schema.setTypes(Set.of(NULL_TYPE));
    return schema;
  }

  private static Map<String, Class<?>> findRecords(String... packageNames) {
    ClassPathScanningCandidateComponentProvider scanner =
        new ClassPathScanningCandidateComponentProvider(false);
    scanner.addIncludeFilter(new AssignableTypeFilter(Record.class));

    Map<String, Class<?>> types = new TreeMap<>();
    ClassLoader classLoader = ResponseSchemaCustomizer.class.getClassLoader();
    for (String packageName : packageNames) {
      for (BeanDefinition candidate : scanner.findCandidateComponents(packageName)) {
        String className = candidate.getBeanClassName();
        if (className != null) {
          Class<?> type = ClassUtils.resolveClassName(className, classLoader);
          io.swagger.v3.oas.annotations.media.Schema named =
              type.getAnnotation(io.swagger.v3.oas.annotations.media.Schema.class);
          types.put(
              named != null && !named.name().isBlank() ? named.name() : type.getSimpleName(), type);
        }
      }
    }
    return types;
  }
}
