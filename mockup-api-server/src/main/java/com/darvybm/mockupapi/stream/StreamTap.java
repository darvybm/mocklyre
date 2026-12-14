package com.darvybm.mockupapi.stream;

import java.util.Map;
import org.jspecify.annotations.Nullable;

/**
 * Hears every event a stream sends, as made, before any of the stream's chaos alters it; a stream
 * with a tap makes its events even with nobody connected. Called on the stream's own thread, so it
 * must return at once.
 */
@FunctionalInterface
public interface StreamTap {

  /**
   * @param type what the event's type field says, when the stream has notices; null otherwise
   */
  void sent(Map<String, Object> event, @Nullable String type);
}
