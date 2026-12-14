package com.darvybm.mockupapi.dto.request;

import com.darvybm.mockupapi.model.enums.ImportAction;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.Map;

public record ImportRequest(
    @Schema(description = "The document, as JSON or YAML text.")
        @NotNull
        @Size(max = ImportRequest.MAX_LENGTH)
        String content,
    @Schema(description = "True to only tell what would happen, changing nothing.") boolean preview,
    @Schema(
            description =
                "What to do with each piece, by its key; a piece left out gets its default.")
        @Size(max = 2000)
        Map<String, @NotNull ImportAction> actions) {

  /** Characters a document may have: about 50 MB. */
  public static final int MAX_LENGTH = 50_000_000;

  public ImportRequest {
    actions = actions == null ? Map.of() : actions;
  }
}
