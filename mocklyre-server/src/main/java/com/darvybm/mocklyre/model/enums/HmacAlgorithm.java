package com.darvybm.mocklyre.model.enums;

/** The hash of an HMAC signature. */
public enum HmacAlgorithm {
  SHA1("HmacSHA1"),
  SHA256("HmacSHA256"),
  SHA512("HmacSHA512");

  private final String jca;

  HmacAlgorithm(String jca) {
    this.jca = jca;
  }

  /** Its name for {@link javax.crypto.Mac}. */
  public String jca() {
    return jca;
  }
}
