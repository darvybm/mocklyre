package com.darvybm.mockupapi.model.enums;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(
    description =
        "What a destination is doing: sending, paused, failing, or waiting for the\n"
            + "stream to run.")
public enum DestinationStatus {
  SENDING,
  PAUSED,
  ERROR,
  IDLE
}
