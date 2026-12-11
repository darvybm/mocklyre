package com.darvybm.mockupapi.dto.request;

import com.darvybm.mockupapi.model.enums.DataLocale;
import com.darvybm.mockupapi.model.enums.ErrorFormat;
import com.darvybm.mockupapi.model.enums.NamingConvention;
import com.darvybm.mockupapi.model.enums.PaginationStyle;
import com.darvybm.mockupapi.model.enums.ResponseEnvelope;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.jspecify.annotations.Nullable;

public record ProjectSettingsRequest(
    @NotNull PaginationStyle paginationStyle,
    @NotNull ResponseEnvelope responseEnvelope,
    @NotNull NamingConvention namingConvention,
    @NotNull ErrorFormat errorFormat,
    boolean corsEnabled,
    @Size(max = 20) List<String> allowedOrigins,
    @Min(0) @Max(10_000) int defaultDelayMs,
    @Schema(description = "Left out, the current value is kept.") @Nullable Boolean autoSnapshots,
    @Schema(description = "From 1 to 10. Left out, the current value is kept.") @Min(1) @Max(10)
        @Nullable Integer autoSnapshotsKeep,
    @Schema(
            description =
                "Language and region of the generated data. Left out, the current value is kept.")
        @Nullable DataLocale dataLocale) {

  /** Settings from clients that do not know about automatic snapshots. */
  public ProjectSettingsRequest(
      PaginationStyle paginationStyle,
      ResponseEnvelope responseEnvelope,
      NamingConvention namingConvention,
      ErrorFormat errorFormat,
      boolean corsEnabled,
      List<String> allowedOrigins,
      int defaultDelayMs) {
    this(
        paginationStyle,
        responseEnvelope,
        namingConvention,
        errorFormat,
        corsEnabled,
        allowedOrigins,
        defaultDelayMs,
        null,
        null,
        null);
  }
}
