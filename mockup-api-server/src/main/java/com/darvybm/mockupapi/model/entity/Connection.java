package com.darvybm.mockupapi.model.entity;

import com.darvybm.mockupapi.model.enums.ConnectionStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.jspecify.annotations.Nullable;

/**
 * How a project reaches an outside service, such as a Kafka cluster. Its settings are a JSON
 * object; its secrets a JSON object sealed with the server's key (see SecretBox).
 */
@Getter
@Setter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Entity
@Table(name = "connections")
public class Connection extends BaseEntity {

  public static final int MAX_PER_PROJECT = 50;

  @Column(name = "project_id", nullable = false, updatable = false)
  private UUID projectId;

  @Column(nullable = false, length = 80)
  private String name;

  /** A ConnectorKind's name. */
  @Column(nullable = false, length = 40, updatable = false)
  private String kind;

  /** JSON of the settings that are not secret. */
  @Column(name = "settings", nullable = false)
  private String settingsJson;

  /** The secrets' JSON, sealed. */
  @Column(name = "secrets", nullable = false)
  private String sealedSecrets;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 20)
  private ConnectionStatus status;

  @Column(name = "last_error", length = 500)
  private @Nullable String lastError;

  @Column(name = "last_tested_at")
  private @Nullable Instant lastTestedAt;

  public Connection(UUID projectId, String kind) {
    this.projectId = projectId;
    this.kind = kind;
  }
}
