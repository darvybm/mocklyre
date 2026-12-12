package com.darvybm.mockupapi.stream;

import com.darvybm.mockupapi.model.enums.StreamChaosKind;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/**
 * Hears every event a stream sends; a stream with a tap makes its events even with nobody
 * connected. Called on the stream's own thread, so it must return at once.
 */
@FunctionalInterface
public interface StreamTap {

  /**
   * An event as made, before any of the stream's chaos altered it; copies the chaos repeats are not
   * heard again.
   *
   * @param type what the event's type field says, when the stream has notices; null otherwise
   */
  void sent(Map<String, Object> event, @Nullable String type);

  /**
   * An event as it went out: with the text the stream's chaos left (broken, drifted...), and once
   * more for each copy the chaos repeats. By default only the events as made reach {@link #sent}.
   *
   * @param text the JSON as sent
   * @param chaos the chaos that touched it, if any
   */
  default void delivered(
      Map<String, Object> event,
      @Nullable String type,
      String text,
      @Nullable StreamChaosKind chaos) {
    if (chaos != StreamChaosKind.DUPLICATES) {
      sent(event, type);
    }
  }
}
