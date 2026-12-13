package com.darvybm.mocklyre.dto.request;

import com.darvybm.mocklyre.model.enums.ImportAction;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.Map;
import org.jspecify.annotations.Nullable;

public record ImportRequest(
    @Schema(description = "The document, as JSON or YAML text, or a cURL command.")
        @NotNull
        @Size(max = ImportRequest.MAX_LENGTH)
        String content,
    @Schema(description = "True to only tell what would happen, changing nothing.") boolean preview,
    @Schema(
            description =
                "What to do with each piece, by its key; a piece left out gets its default.")
        @Size(max = 2000)
        Map<String, @NotNull ImportAction> actions,
    @Schema(
            description =
                "A cURL command only: the body its endpoint answers, such as the real response"
                    + " pasted; null or empty for {}.")
        @Size(max = 60_000)
        @Nullable String response) {

  /** Characters a document may have: about 50 MB. */
  public static final int MAX_LENGTH = 50_000_000;

  /** A document that is not a cURL command. */
  public ImportRequest(String content, boolean preview, Map<String, ImportAction> actions) {
    this(content, preview, actions, null);
  }

  public ImportRequest {
    actions = actions == null ? Map.of() : actions;
  }
}
