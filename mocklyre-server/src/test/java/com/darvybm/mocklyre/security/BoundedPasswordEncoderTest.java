package com.darvybm.mocklyre.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

class BoundedPasswordEncoderTest {

  private final AtomicInteger working = new AtomicInteger();
  private final AtomicInteger most = new AtomicInteger();

  private final PasswordEncoder slow =
      new PasswordEncoder() {
        @Override
        public String encode(CharSequence rawPassword) {
          return "hash of " + rawPassword;
        }

        @Override
        public boolean matches(CharSequence rawPassword, String encodedPassword) {
          most.accumulateAndGet(working.incrementAndGet(), Math::max);
          try {
            Thread.sleep(10);
          } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
          }
          working.decrementAndGet();
          return encode(rawPassword).equals(encodedPassword);
        }
      };

  @Test
  void checksOnlyAFewAtOnceAndAllInTheEnd() {
    BoundedPasswordEncoder encoder = new BoundedPasswordEncoder(slow, 2);
    AtomicInteger right = new AtomicInteger();

    try (ExecutorService people = Executors.newVirtualThreadPerTaskExecutor()) {
      for (int i = 0; i < 30; i++) {
        people.submit(() -> {
          if (encoder.matches("secret", "hash of secret")) {
            right.incrementAndGet();
          }
        });
      }
    }

    assertThat(right).hasValue(30);
    assertThat(most.get()).isBetween(1, 2);
  }
}
