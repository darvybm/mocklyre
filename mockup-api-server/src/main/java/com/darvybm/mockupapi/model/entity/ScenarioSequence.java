package com.darvybm.mockupapi.model.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.jspecify.annotations.Nullable;

/**
 * Scenarios one after the other, each for a while, once or over and over. Where a running one is
 * comes from when it started.
 */
@Getter
@Setter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Entity
@Table(name = "scenario_sequences")
public class ScenarioSequence extends BaseEntity {

  public static final int MAX_PER_PROJECT = 10;
  public static final int MAX_STEPS = 20;
  public static final int MIN_SECONDS = 5;
  public static final int MAX_SECONDS = 86_400;

  @Column(name = "project_id", nullable = false, updatable = false)
  private UUID projectId;

  @Column(nullable = false, length = 80)
  private String name;

  /** JSON list of ScenarioSequenceStep. */
  @Column(name = "steps", nullable = false)
  private String stepsJson;

  @Column(nullable = false)
  private boolean loop;

  @Column(nullable = false)
  private boolean running;

  @Column(name = "started_at")
  private @Nullable Instant startedAt;

  public ScenarioSequence(UUID projectId) {
    this.projectId = projectId;
  }
}
