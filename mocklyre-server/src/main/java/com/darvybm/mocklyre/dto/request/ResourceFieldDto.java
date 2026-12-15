package com.darvybm.mocklyre.dto.request;

import com.darvybm.mocklyre.model.enums.FieldType;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonInclude.Include;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * A field of a resource, as the API takes and returns it and as it is stored. Objects hold fields
 * of their own and arrays describe their items, up to three levels in all.
 */
public record ResourceFieldDto(
    @Schema(
            description =
                "Letters, digits and underscores, not starting with a digit; ignored for ARRAY items.")
        @NotNull
        @Size(max = 60)
        String name,
    @NotNull FieldType type,
    @Schema(
            requiredMode = RequiredMode.REQUIRED,
            description =
                "How values are made: a fake data generator such as \"commerce.price\", \"oneOf\""
                    + " (one of the args), \"fixed\" (always `value`), \"manual\" (nothing is made"
                    + " up: a person types it; only in a resource), or null for a plain value of"
                    + " the type.")
        @Size(max = 60)
        @Nullable String generator,
    @ArraySchema(
            schema = @Schema(types = {"string", "number", "boolean", "null"}),
            arraySchema =
                @Schema(
                    requiredMode = RequiredMode.REQUIRED,
                    description =
                        "Generator arguments in order, such as [5, 60, 2] for commerce.price (min,"
                            + " max, decimals); null keeps an argument's default. For ARRAY, the"
                            + " item count [min, max]."))
        @Size(max = 50)
        List<@Nullable Object> args,
    @Schema(requiredMode = RequiredMode.REQUIRED) boolean required,
    @Schema(requiredMode = RequiredMode.REQUIRED, description = "No two records share the value.")
        boolean unique,
    @Schema(
            requiredMode = RequiredMode.REQUIRED,
            description =
                "Base path of the resource this field points to, such as \"/trainers\"; null"
                    + " otherwise.")
        @Size(max = 255)
        @Nullable String references,
    @Schema(
            description =
                "\"oneOf\": how often each value comes out, in the order of args; [3, 1] makes the"
                    + " first three times as likely. Null or left out for all equally likely.")
        @JsonInclude(Include.NON_NULL)
        @Size(max = 50)
        @Nullable List<Double> weights,
    @Schema(description = "The value of a \"fixed\" field.") @JsonInclude(Include.NON_NULL)
        Object value,
    @Schema(description = "OBJECT: its fields.")
        @JsonInclude(Include.NON_NULL)
        @Valid
        @Size(max = 50)
        List<ResourceFieldDto> fields,
    @Schema(description = "ARRAY: what each item is; its name is ignored.")
        @JsonInclude(Include.NON_NULL)
        @Valid
        ResourceFieldDto items) {

  public ResourceFieldDto {
    args = args == null ? List.of() : args;
  }

  /** A plain field: values of its type, or of a generator. */
  public static ResourceFieldDto of(String name, FieldType type, @Nullable String generator) {
    return new ResourceFieldDto(
        name, type, generator, List.of(), true, false, null, null, null, null, null);
  }

  /** The fields nested in this one: an object's, or those of the objects an array holds. */
  public List<ResourceFieldDto> children() {
    return switch (type) {
      case OBJECT -> fields;
      case ARRAY -> items == null ? null : items.fields();
      default -> null;
    };
  }
}
