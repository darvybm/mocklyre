package com.darvybm.mockupapi.model.enums;

/** Something a document could not carry or an import could not do. */
public enum PortableWarningCode {
  SECRETS_REMOVED,
  AUTH_REMOVED,
  SNAPSHOT_DROPPED,
  REPLAY_DROPPED,
  MISSING_REFERENCE,
  PROJECT_SETTINGS
}
