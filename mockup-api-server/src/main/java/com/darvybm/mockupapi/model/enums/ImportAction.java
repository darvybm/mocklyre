package com.darvybm.mockupapi.model.enums;

import io.swagger.v3.oas.annotations.media.Schema;

/** What importing does with a piece. */
@Schema(
    description =
        "What importing does with a piece: create it, create a copy under another path or name,"
            + " replace the one that exists, or leave it out.")
public enum ImportAction {
  CREATE,
  COPY,
  REPLACE,
  SKIP
}
