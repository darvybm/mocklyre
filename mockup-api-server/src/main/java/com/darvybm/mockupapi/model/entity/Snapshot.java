package com.darvybm.mockupapi.model.entity;

import com.darvybm.mockupapi.model.enums.SnapshotAction;
import com.darvybm.mockupapi.model.enums.SnapshotKind;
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

/** The records of every resource of a project at a moment; the records are in SnapshotData. */
@Getter
@Setter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Entity
@Table(name = "snapshots")
public class Snapshot extends BaseEntity {

  @Column(name = "project_id", nullable = false, updatable = false)
  private UUID projectId;

  @Column(nullable = false, length = 80)
  private String name;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 10)
  private SnapshotKind kind;

  @Enumerated(EnumType.STRING)
  @Column(length = 20)
  private @Nullable SnapshotAction action;

  @Column(name = "action_target", length = 100)
  private @Nullable String actionTarget;

  @Column(name = "resource_count", nullable = false)
  private int resourceCount;

  @Column(name = "record_count", nullable = false)
  private int recordCount;

  @Column(name = "size_bytes", nullable = false)
  private long sizeBytes;

  public Snapshot(UUID projectId, String name, SnapshotKind kind) {
    this.projectId = projectId;
    this.name = name;
    this.kind = kind;
  }
}
