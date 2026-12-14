package com.darvybm.mockupapi.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.darvybm.mockupapi.exception.InvalidFileException;
import com.darvybm.mockupapi.model.enums.StreamReplayFormat;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class ReplayFileReaderTest {

  private final JsonMapper mapper = JsonMapper.builder().build();

  @Test
  void readsNdjsonWithTimesAndSkipsBadLines() {
    String content =
        """
        {"at":"2026-01-01T00:00:00Z","temp":20}
        not json
        [1,2]
        {"at":"2026-01-01T00:00:30Z","temp":21}
        """;
    ReplayFileReader.Read read = ReplayFileReader.read("events.ndjson", content, mapper);
    assertThat(read.format()).isEqualTo(StreamReplayFormat.NDJSON);
    assertThat(read.events()).hasSize(2);
    assertThat(read.durationSeconds()).isEqualTo(30);
    assertThat(read.skipped())
        .extracting("reason")
        .containsExactly("INVALID_JSON", "NOT_AN_OBJECT");
  }

  @Test
  void readsRecordingsAsDownloaded() {
    String content =
        """
        {"at":"2026-01-01T00:00:00Z","event":{"id":1}}
        {"at":"2026-01-01T00:00:02Z","event":{"id":2}}
        """;
    ReplayFileReader.Read read = ReplayFileReader.read("recording.ndjson", content, mapper);
    assertThat(read.events().getFirst().event()).containsEntry("id", 1);
    assertThat(read.durationSeconds()).isEqualTo(2);
  }

  @Test
  void readsCsvWithTypedCells() {
    String content = "id,name,active,score\n1,\"Ana, M\",true,9.5\n2,Luis,false,\n3,bad\n";
    ReplayFileReader.Read read = ReplayFileReader.read("rows.csv", content, mapper);
    assertThat(read.format()).isEqualTo(StreamReplayFormat.CSV);
    assertThat(read.events()).hasSize(2);
    assertThat(read.events().getFirst().event())
        .containsEntry("id", 1L)
        .containsEntry("name", "Ana, M")
        .containsEntry("active", true)
        .containsEntry("score", 9.5);
    assertThat(read.events().get(1).event()).containsEntry("score", null);
    assertThat(read.durationSeconds()).isNull();
    assertThat(read.skipped()).singleElement().extracting("line").isEqualTo(4);
  }

  @Test
  void refusesAFileWithoutEvents() {
    assertThatThrownBy(() -> ReplayFileReader.read("x.ndjson", "{oops\n", mapper))
        .isInstanceOf(InvalidFileException.class);
  }
}
