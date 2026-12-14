package com.darvybm.mocklyre.security;

import java.util.concurrent.Semaphore;
import org.jspecify.annotations.Nullable;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * Hashes only a few passwords at once. Hashing is slow on purpose and keeps a processor busy, so
 * many people signing in together would leave none for the mocks; they wait their turn instead.
 */
public final class BoundedPasswordEncoder implements PasswordEncoder {

  private final PasswordEncoder encoder;
  private final Semaphore turns;

  public BoundedPasswordEncoder(PasswordEncoder encoder, int atOnce) {
    this.encoder = encoder;
    this.turns = new Semaphore(Math.max(1, atOnce), true);
  }

  @Override
  public @Nullable String encode(@Nullable CharSequence rawPassword) {
    turns.acquireUninterruptibly();
    try {
      return encoder.encode(rawPassword);
    } finally {
      turns.release();
    }
  }

  @Override
  public boolean matches(@Nullable CharSequence rawPassword, @Nullable String encodedPassword) {
    turns.acquireUninterruptibly();
    try {
      return encoder.matches(rawPassword, encodedPassword);
    } finally {
      turns.release();
    }
  }

  @Override
  public boolean upgradeEncoding(@Nullable String encodedPassword) {
    return encoder.upgradeEncoding(encodedPassword);
  }
}
