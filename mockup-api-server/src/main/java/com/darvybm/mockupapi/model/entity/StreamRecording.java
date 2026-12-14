package com.darvybm.mockupapi.model.entity;

import com.darvybm.mockupapi.model.enums.StreamRecordingStatus;
import com.darvybm.mockupapi.model.enums.StreamRecordingStopper;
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
import lombok.Setter;
import org.jspecify.annotations.Nullable;

/**
 * Minutes of a stream's events kept on request. While it records, its events are in memory; when it
 * ends they are written to the content column as NDJSON, read on their own.
 */
@Getter
@Setter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Entity
@Table(name = "stream_recordings")
public class StreamRecording {

  /** Recordings kept per stream; the oldest go. */
  public static final int KEPT = 10;

  public static final int MAX_EVENTS = 10_000;
  public static final int MAX_SECONDS = 300;

  @Id private UUID id;

  @Column(name = "stream_id", nullable = false, updatable = false)
  private UUID streamId;

  @Column(name = "started_at", nullable = false, updatable = false)
  private Instant startedAt;

  @Column(name = "ended_at")
  private @Nullable Instant endedAt;

  @Column(nullable = false)
  private int events;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 20)
  private StreamRecordingStatus status;

  @Enumerated(EnumType.STRING)
  @Column(name = "stopped_by", length = 10)
  private @Nullable StreamRecordingStopper stoppedBy;

  public StreamRecording(UUID streamId, Instant startedAt) {
    this.id = UUID.randomUUID();
    this.streamId = streamId;
    this.startedAt = startedAt;
    this.status = StreamRecordingStatus.RECORDING;
  }
}
