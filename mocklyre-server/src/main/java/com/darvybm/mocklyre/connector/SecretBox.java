package com.darvybm.mocklyre.connector;

import com.darvybm.mocklyre.config.ConnectorProperties;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * Encrypts the connections' secrets with AES-GCM under the server's key: MOCKLYRE_SECRET_KEY when
 * it is set, otherwise a key made the first time and kept in a file. What it seals is "v1:"
 * followed by the nonce and the ciphertext in Base64.
 */
@Slf4j
@Component
public class SecretBox {

  private static final String PREFIX = "v1:";
  private static final int KEY_BYTES = 32;
  private static final int NONCE_BYTES = 12;
  private static final int TAG_BITS = 128;
  private static final SecureRandom RANDOM = new SecureRandom();

  private final SecretKey key;

  public SecretBox(ConnectorProperties properties) {
    this.key = new SecretKeySpec(keyBytes(properties), "AES");
  }

  public String seal(String plain) {
    byte[] nonce = new byte[NONCE_BYTES];
    RANDOM.nextBytes(nonce);
    try {
      Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
      cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, nonce));
      byte[] sealed = cipher.doFinal(plain.getBytes(StandardCharsets.UTF_8));
      return PREFIX
          + Base64.getEncoder()
              .encodeToString(
                  ByteBuffer.allocate(nonce.length + sealed.length).put(nonce).put(sealed).array());
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException("Could not encrypt a secret", e);
    }
  }

  /**
   * @throws IllegalStateException when it was sealed with another key, or is not sealed
   */
  public String open(String sealed) {
    if (!sealed.startsWith(PREFIX)) {
      throw new IllegalStateException("Not a sealed secret");
    }
    byte[] all = Base64.getDecoder().decode(sealed.substring(PREFIX.length()));
    try {
      Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
      cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, all, 0, NONCE_BYTES));
      return new String(
          cipher.doFinal(all, NONCE_BYTES, all.length - NONCE_BYTES), StandardCharsets.UTF_8);
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException(
          "The secrets were saved with another key: set MOCKLYRE_SECRET_KEY to that key, or enter"
              + " them again",
          e);
    }
  }

  private static byte[] keyBytes(ConnectorProperties properties) {
    String given = properties.secretKey();
    if (given != null && !given.isBlank()) {
      return decoded(given.strip(), "MOCKLYRE_SECRET_KEY");
    }
    Path file = properties.keyFile().toAbsolutePath();
    try {
      if (Files.exists(file)) {
        return decoded(Files.readString(file).strip(), file.toString());
      }
      byte[] made = new byte[KEY_BYTES];
      RANDOM.nextBytes(made);
      Files.createDirectories(file.getParent());
      Files.writeString(file, Base64.getEncoder().encodeToString(made) + "\n");
      try {
        Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-------"));
      } catch (UnsupportedOperationException e) {
        // Not a POSIX file system (Windows): the folder's own permissions apply.
      }
      log.info(
          "Made the key that encrypts connection secrets at {}. Keep it, or set"
              + " MOCKLYRE_SECRET_KEY to its contents.",
          file);
      return made;
    } catch (IOException e) {
      throw new UncheckedIOException("Could not read or make the secret key at " + file, e);
    }
  }

  private static byte[] decoded(String base64, String from) {
    byte[] bytes;
    try {
      bytes = Base64.getDecoder().decode(base64);
    } catch (IllegalArgumentException e) {
      throw new IllegalStateException("The secret key in " + from + " is not Base64", e);
    }
    if (bytes.length != KEY_BYTES) {
      throw new IllegalStateException(
          "The secret key in " + from + " must be 32 bytes, written in Base64");
    }
    return bytes;
  }
}
