package com.darvybm.mocklyre.model.enums;

/** Something a document could not carry or an import could not do. */
public enum PortableWarningCode {
  SECRETS_REMOVED,
  AUTH_REMOVED,
  SNAPSHOT_DROPPED,
  REPLAY_DROPPED,
  MISSING_REFERENCE,
  PROJECT_SETTINGS,
  /** An endpoint checks a signature, whose key does not travel: it is imported without it. */
  SIGNATURE_REMOVED,
  /** An operation of another format that has no place in Mocklyre, such as HEAD /pets. */
  SKIPPED_OPERATION
}
