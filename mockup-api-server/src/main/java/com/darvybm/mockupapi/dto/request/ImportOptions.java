package com.darvybm.mockupapi.dto.request;

import com.darvybm.mockupapi.model.enums.ImportAction;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.Map;

/** What an import of a file does, sent next to the file: as ImportRequest, without the content. */
public record ImportOptions(
    @Schema(description = "True to only tell what would happen, changing nothing.") boolean preview,
    @Schema(
            description =
                "What to do with each piece, by its key; a piece left out gets its default.")
        @Size(max = 2000)
        Map<String, @NotNull ImportAction> actions) {

  /** No preview and every piece with its default. */
  public static final ImportOptions NONE = new ImportOptions(false, Map.of());

  public ImportOptions {
    actions = actions == null ? Map.of() : actions;
  }
}
