package com.darvybm.mocklyre.model.enums;

/** Something that happened to a client's connection. */
public enum StreamClientEventKind {
  CONNECTED,
  SUBSCRIBED,
  PAUSED,
  RESUMED,
  DROPPED,
  RECONNECTED
}
