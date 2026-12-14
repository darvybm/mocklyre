package com.darvybm.mockupapi.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class ResourceDataTest {

  @Test
  void theStoredSearchTextDropsTheSameAccentsAsTheServer() throws IOException {
    String migration;
    try (InputStream in =
        getClass().getResourceAsStream("/db/migration/V18__record_search_text.sql")) {
      migration = new String(in.readAllBytes(), StandardCharsets.UTF_8);
    }
    assertThat(migration)
        .contains("'" + ResourceData.accented() + "'")
        .contains("'" + ResourceData.plain() + "'");
  }

  @Test
  void normalizesTextAsSearchesCompareIt() {
    assertThat(ResourceData.normalize("Bogotá ÑANDÚ")).isEqualTo("bogota nandu");
  }

  @Test
  void keysNumbersWithoutANeedlessFraction() {
    assertThat(ResourceData.keyOf(7.0)).isEqualTo("7");
    assertThat(ResourceData.keyOf(7.5)).isEqualTo("7.5");
    assertThat(ResourceData.keyOf("abc")).isEqualTo("abc");
    assertThat(ResourceData.keyOf(null)).isEmpty();
  }
}
