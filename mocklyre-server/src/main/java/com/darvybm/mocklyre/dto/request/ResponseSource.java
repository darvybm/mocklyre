package com.darvybm.mocklyre.dto.request;

import com.darvybm.mocklyre.model.enums.SourceAction;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * Where a response takes its data: the records of a resource of the project, instead of a fixed
 * body. The response's body, when it has one, is then the shape of the answer, with {{items}},
 * {{item}} and the paging values where they go.
 */
public record ResponseSource(
    @Schema(description = "Base path of the resource, such as /users.") @NotBlank @Size(max = 255)
        String resourcePath,
    @NotNull SourceAction action,
    @Schema(
            description =
                "Id of the record for GET, UPDATE and DELETE, usually a variable such as"
                    + " {{request.path.id}}.")
        @Size(max = 255)
        @Nullable String key,
    @Schema(description = "LIST only: the records it returns have these values.") @Size(max = 10)
        @Nullable List<@Valid @NotNull Filter> filters,
    @Schema(description = "Fields it returns of each record; null or empty for all of them.")
        @Size(max = 50)
        @Nullable List<@NotBlank @Size(max = 60) String> fields,
    @Schema(
            description =
                "CREATE and UPDATE: the values it saves, as a JSON object that may use variables."
                    + " Null saves the request's body.")
        @Size(max = 10_000)
        @Nullable String changes) {

  /** Records whose field has this value, which may be a variable such as {{request.path.id}}. */
  public record Filter(
      @NotBlank @Size(max = 60) String field, @NotNull @Size(max = 255) String value) {}

  /** The same, reading from another resource: the one a moved or copied resource now has. */
  public ResponseSource withResourcePath(String path) {
    return new ResponseSource(path, action, key, filters, fields, changes);
  }
}
