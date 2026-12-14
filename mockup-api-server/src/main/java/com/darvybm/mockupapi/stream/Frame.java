package com.darvybm.mockupapi.stream;

import com.darvybm.mockupapi.model.enums.StreamChaosKind;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/**
 * One event as the stream sends it, made once and shared by every client: its text, and its
 * Server-Sent Events form, built the first time an SSE client needs it.
 *
 * @param seq its number in the stream, the SSE id a client resumes from
 * @param source the id of the source that sent it, when the stream has sources
 * @param type what its type field says, when the stream has notices
 * @param text the JSON as sent; broken on purpose with BROKEN_JSON
 * @param parts the two halves it goes in with SPLIT_MESSAGES; null when whole
 * @param event the event as made, before any chaos broke it
 * @param chaos the chaos that altered it, if any, and on what field
 * @param manual sent by hand, outside the rhythm
 */
record Frame(
    long seq,
    Instant at,
    @Nullable String source,
    @Nullable String type,
    String text,
    String @Nullable [] parts,
    Map<String, Object> event,
    @Nullable StreamChaosKind chaos,
    @Nullable String detail,
    boolean manual,
    Sse sse) {

  Frame(
      long seq,
      Instant at,
      @Nullable String source,
      @Nullable String type,
      String text,
      String @Nullable [] parts,
      Map<String, Object> event,
      @Nullable StreamChaosKind chaos,
      @Nullable String detail,
      boolean manual) {
    this(seq, at, source, type, text, parts, event, chaos, detail, manual, new Sse());
  }

  /** The same event once more, as DUPLICATES sends it: same number, same text. */
  Frame again() {
    return new Frame(
        seq, at, source, type, text, parts, event, StreamChaosKind.DUPLICATES, null, manual, sse);
  }

  /** The bytes an SSE client gets, in one write or, split, in two. */
  byte[][] sseWrites() {
    return sse.of(this);
  }

  /** The SSE form, made at most once however many clients read it. */
  static final class Sse {

    private volatile byte @Nullable [][] writes;

    byte[][] of(Frame frame) {
      byte[][] made = writes;
      if (made == null) {
        String head = "id: " + frame.seq() + "\ndata: ";
        made =
            frame.parts() == null
                ? new byte[][] {bytes(head + frame.text() + "\n\n")}
                : new byte[][] {bytes(head + frame.parts()[0]), bytes(frame.parts()[1] + "\n\n")};
        writes = made;
      }
      return made;
    }

    private static byte[] bytes(String text) {
      return text.getBytes(StandardCharsets.UTF_8);
    }
  }
}
