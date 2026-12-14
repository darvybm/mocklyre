package com.darvybm.mockupapi.model.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * One record of a resource: a JSON object, its key (the id field's value as text) and its place in
 * the list. Records change often and in bulk, so they have no auditing or version columns.
 */
@Getter
@Setter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Entity
@Table(name = "resource_records")
public class MockRecord {

  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  private UUID id;

  @Column(name = "resource_id", nullable = false, updatable = false)
  private UUID resourceId;

  @Column(name = "record_key", nullable = false)
  private String recordKey;

  @Column(nullable = false)
  private long position;

  @Column(nullable = false)
  private String data;

  public MockRecord(UUID resourceId, String recordKey, long position, String data) {
    this.resourceId = resourceId;
    this.recordKey = recordKey;
    this.position = position;
    this.data = data;
  }
}
