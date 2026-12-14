package com.darvybm.mockupapi.model.enums;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Outcome of the last connection test: never tested, worked or failed.")
public enum ConnectionStatus {
  UNTESTED,
  OK,
  ERROR
}
