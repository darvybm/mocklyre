package com.darvybm.mockupapi.stream;

/**
 * A repeatable random sequence, number for number the one the app's seeded.ts makes (mulberry32),
 * so a source tells the same story in the app's previews and on the server.
 */
final class Seeded {

  private static final double TWO_TO_32 = 4_294_967_296.0;
  private static final int STEP = 0x6d2b79f5;

  private final double seed;
  private int state;
  private boolean started;

  Seeded(double seed) {
    this.seed = seed;
  }

  /** The next number, from 0 (inclusive) to 1 (exclusive). */
  double next() {
    if (started) {
      state += STEP;
    } else {
      // JavaScript adds in floating point first and only then keeps 32 bits.
      state = toInt32(seed + STEP);
      started = true;
    }
    int mixed = (state ^ (state >>> 15)) * (1 | state);
    mixed = (mixed + ((mixed ^ (mixed >>> 7)) * (61 | mixed))) ^ mixed;
    return Integer.toUnsignedLong(mixed ^ (mixed >>> 14)) / TWO_TO_32;
  }

  /** JavaScript's ToInt32: the whole part of a number, kept to 32 bits. */
  static int toInt32(double value) {
    if (Double.isNaN(value) || Double.isInfinite(value)) {
      return 0;
    }
    double whole = value < 0 ? Math.ceil(value) : Math.floor(value);
    double modulo = whole % TWO_TO_32;
    if (modulo < 0) {
      modulo += TWO_TO_32;
    }
    return (int) (long) modulo;
  }
}
