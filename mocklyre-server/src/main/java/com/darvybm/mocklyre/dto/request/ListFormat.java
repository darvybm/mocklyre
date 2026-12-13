package com.darvybm.mocklyre.dto.request;

import com.darvybm.mocklyre.model.enums.PaginationStyle;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;

/**
 * How a resource's lists look when they do not follow the project: the paging, the names of its
 * query parameters and the body around the records.
 */
public record ListFormat(
    @NotNull PaginationStyle paginationStyle,
    @Schema(
            description =
                "Query parameter that says where the page starts: page, offset or cursor by"
                    + " default.")
        @Size(max = 40)
        @Pattern(regexp = PARAM, message = "must be a query parameter name such as page")
        @Nullable String startParam,
    @Schema(description = "Query parameter that says how many records: size or limit by default.")
        @Size(max = 40)
        @Pattern(regexp = PARAM, message = "must be a query parameter name such as per_page")
        @Nullable String sizeParam,
    @Schema(
            description =
                "JSON around the records, with {{items}}, {{total}}, {{page}}, {{size}},"
                    + " {{totalPages}}, {{offset}}, {{limit}} and {{nextCursor}} where they go."
                    + " Null for the records alone, with the paging in headers.")
        @Size(max = 10_000)
        @Nullable String envelope) {

  static final String PARAM = "^[A-Za-z_][A-Za-z0-9_.\\[\\]-]*$";

  /** The parameter that says where the page starts, as asked or the style's own. */
  public String start() {
    if (startParam != null && !startParam.isBlank()) {
      return startParam.strip();
    }
    return switch (paginationStyle) {
      case PAGE -> "page";
      case OFFSET -> "offset";
      case CURSOR -> "cursor";
    };
  }

  /** The parameter that says how many records, as asked or the style's own. */
  public String size() {
    if (sizeParam != null && !sizeParam.isBlank()) {
      return sizeParam.strip();
    }
    return paginationStyle == PaginationStyle.PAGE ? "size" : "limit";
  }
}
