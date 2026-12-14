package com.darvybm.mocklyre.model.entity;

import java.security.SecureRandom;

/** Keys a test sends in X-Control-Key to a piece's control endpoints, such as "ck_8Fq2...". */
public final class ControlKeys {

  private static final String ALPHANUMERIC =
      "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";
  private static final SecureRandom RANDOM = new SecureRandom();
  private static final int LENGTH = 24;

  private ControlKeys() {}

  public static String next() {
    StringBuilder key = new StringBuilder("ck_");
    for (int i = 0; i < LENGTH; i++) {
      key.append(ALPHANUMERIC.charAt(RANDOM.nextInt(ALPHANUMERIC.length())));
    }
    return key.toString();
  }
}
