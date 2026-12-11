package com.darvybm.mockupapi.model.entity;

import com.darvybm.mockupapi.model.enums.StreamChannel;
import com.darvybm.mockupapi.model.enums.StreamSource;
import com.darvybm.mockupapi.model.enums.StreamStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.jspecify.annotations.Nullable;

/**
 * A stream of live events a project's mock API sends at its path, over SSE or WebSocket. What makes
 * the events is one JSON document (see StreamDefinition); the events are never stored.
 */
@Getter
@Setter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Entity
@Table(name = "streams")
public class MockStream extends BaseEntity {

  public static final int MAX_PER_PROJECT = 50;

  @Column(name = "project_id", nullable = false, updatable = false)
  private UUID projectId;

  @Column(nullable = false, length = 100)
  private String name;

  @Column(length = 40)
  private @Nullable String icon;

  @Column(nullable = false)
  private String path;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 20)
  private StreamChannel channel;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 20)
  private StreamStatus status;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 20)
  private StreamSource source;

  @Column(name = "control_key", nullable = false, length = 40)
  private String controlKey;

  /** JSON of the StreamDefinition. */
  @Column(name = "definition", nullable = false)
  private String definitionJson;

  /** JSON of one event as sent. */
  @Column(name = "sample", nullable = false)
  private String sampleJson;

  /** JSON of one event of each notice, by name. */
  @Column(name = "notice_samples", nullable = false)
  private String noticeSamplesJson;

  /** JSON array of the chart's starting values. */
  @Column(name = "recent", nullable = false)
  private String recentJson;

  /** JSON of the StreamRun as of the last change; null without a stop. */
  @Column(name = "run")
  private @Nullable String runJson;

  /** JSON of the StreamPlayback as of the last change; null unless it plays events back. */
  @Column(name = "playback")
  private @Nullable String playbackJson;

  public MockStream(UUID projectId) {
    this.projectId = projectId;
  }
}
