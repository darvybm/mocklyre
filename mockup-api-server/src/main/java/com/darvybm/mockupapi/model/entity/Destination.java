package com.darvybm.mockupapi.model.entity;

import com.darvybm.mockupapi.model.enums.DestinationCompression;
import com.darvybm.mockupapi.model.enums.DestinationFormat;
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
 * Where a stream's events, a resource's record changes or a webhook's deliveries are also sent,
 * through a connection. Exactly one of its owners is set.
 */
@Getter
@Setter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Entity
@Table(name = "destinations")
public class Destination extends BaseEntity {

  public static final int MAX_PER_OWNER = 20;

  @Column(name = "project_id", nullable = false, updatable = false)
  private UUID projectId;

  @Column(name = "stream_id", updatable = false)
  private @Nullable UUID streamId;

  @Column(name = "resource_id", updatable = false)
  private @Nullable UUID resourceId;

  @Column(name = "webhook_id", updatable = false)
  private @Nullable UUID webhookId;

  @Column(name = "connection_id", nullable = false)
  private UUID connectionId;

  @Column(nullable = false)
  private boolean enabled;

  @Column(nullable = false, length = 200)
  private String target;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 10)
  private DestinationFormat format;

  @Column(name = "partition_key", length = 200)
  private @Nullable String partitionKey;

  @Column(name = "batch_size", nullable = false)
  private int batchSize;

  @Column(name = "batch_interval_ms", nullable = false)
  private int batchIntervalMs;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 10)
  private DestinationCompression compression;

  @Column(name = "apply_chaos", nullable = false)
  private boolean applyChaos;

  /** For a resource's destinations, the RecordChange names it sends, comma separated. */
  @Column(length = 40)
  private @Nullable String operations;

  /** Events sent, as last saved; the runtime counts ahead of it. */
  @Column(name = "sent_count", nullable = false)
  private long sentCount;

  public Destination(
      UUID projectId,
      @Nullable UUID streamId,
      @Nullable UUID resourceId,
      @Nullable UUID webhookId) {
    this.projectId = projectId;
    this.streamId = streamId;
    this.resourceId = resourceId;
    this.webhookId = webhookId;
  }
}
