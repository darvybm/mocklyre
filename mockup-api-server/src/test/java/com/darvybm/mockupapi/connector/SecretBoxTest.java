package com.darvybm.mockupapi.connector;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.darvybm.mockupapi.config.ConnectorProperties;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SecretBoxTest {

  private static final String KEY = Base64.getEncoder().encodeToString(new byte[32]);

  @TempDir Path folder;

  private ConnectorProperties withKey(String key) {
    return new ConnectorProperties(key, folder.resolve("secret.key"), 10_000, 3);
  }

  @Test
  void opensWhatItSealsAndNeverTheSameWayTwice() {
    SecretBox box = new SecretBox(withKey(KEY));

    String first = box.seal("{\"password\":\"s3cret\"}");
    String second = box.seal("{\"password\":\"s3cret\"}");

    assertThat(first).startsWith("v1:").doesNotContain("s3cret").isNotEqualTo(second);
    assertThat(box.open(first)).isEqualTo("{\"password\":\"s3cret\"}");
  }

  @Test
  void refusesWhatAnotherKeySealed() {
    String sealed = new SecretBox(withKey(KEY)).seal("hola");
    byte[] other = new byte[32];
    other[0] = 1;

    SecretBox box = new SecretBox(withKey(Base64.getEncoder().encodeToString(other)));

    assertThatThrownBy(() -> box.open(sealed))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("MOCKEUS_SECRET_KEY");
  }

  @Test
  void makesAKeyFileTheFirstTimeAndReusesIt() throws Exception {
    String sealed = new SecretBox(withKey(null)).seal("hola");

    assertThat(Files.readString(folder.resolve("secret.key")).strip()).hasSize(44);
    assertThat(new SecretBox(withKey("")).open(sealed)).isEqualTo("hola");
  }

  @Test
  void refusesAKeyOfTheWrongSize() {
    assertThatThrownBy(() -> new SecretBox(withKey("c2hvcnQ=")))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("32 bytes");
  }
}
