package com.darvybm.mockupapi.model.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** The records of a snapshot, as JSON: kept apart so lists of snapshots never load them. */
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Entity
@Table(name = "snapshot_data")
public class SnapshotData {

  @Id
  @Column(name = "snapshot_id")
  private UUID snapshotId;

  @Column(nullable = false, updatable = false)
  private String data;

  public SnapshotData(UUID snapshotId, String data) {
    this.snapshotId = snapshotId;
    this.data = data;
  }
}
