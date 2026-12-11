package com.darvybm.mockupapi.model.enums;

/**
 * How every request is refused: no session (401), an expired token (401) or no permission (403).
 */
public enum ScenarioAuth {
  UNAUTHORIZED,
  EXPIRED,
  FORBIDDEN
}
