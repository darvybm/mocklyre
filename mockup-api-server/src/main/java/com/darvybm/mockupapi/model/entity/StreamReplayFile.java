package com.darvybm.mockupapi.model.entity;

import com.darvybm.mockupapi.model.enums.StreamReplayFormat;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.jspecify.annotations.Nullable;

/**
 * A file of events uploaded to play back, already read. Its events, which can weigh megabytes, live
 * in the content column and are read on their own (StreamReplayFileRepository).
 */
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Entity
@Table(name = "stream_replay_files")
public class StreamReplayFile {

  @Id private UUID id;

  @Column(name = "stream_id", nullable = false, updatable = false)
  private UUID streamId;

  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;

  @Column(nullable = false)
  private String name;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 10)
  private StreamReplayFormat format;

  @Column(nullable = false)
  private int events;

  @Column(name = "duration_seconds")
  private @Nullable Integer durationSeconds;

  /** JSON array of the lines left out. */
  @Column(name = "skipped", nullable = false)
  private String skippedJson;

  /** JSON array of the first events. */
  @Column(name = "sample", nullable = false)
  private String sampleJson;

  public StreamReplayFile(
      UUID streamId,
      Instant createdAt,
      String name,
      StreamReplayFormat format,
      int events,
      @Nullable Integer durationSeconds,
      String skippedJson,
      String sampleJson) {
    this.id = UUID.randomUUID();
    this.streamId = streamId;
    this.createdAt = createdAt;
    this.name = name;
    this.format = format;
    this.events = events;
    this.durationSeconds = durationSeconds;
    this.skippedJson = skippedJson;
    this.sampleJson = sampleJson;
  }
}
