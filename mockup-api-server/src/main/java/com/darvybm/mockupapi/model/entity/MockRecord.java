package com.darvybm.mockupapi.model.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.text.Normalizer;
import java.util.Locale;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * One record of a resource: a JSON object, its key (the id field's value as text) and its place in
 * the list. Records change often and in bulk, so they have no auditing or version columns.
 *
 * <p>Callers name the real records {@link #REAL}; they are stored in the resource's live dataset
 * ({@code MockResource#getLiveDataset}), and only ResourceData turns one into the other, so code
 * reaching the table must go through it. A scenario with data of its own keeps its records in a
 * dataset named by its id.
 */
@Getter
@Setter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Entity
@Table(name = "resource_records")
public class MockRecord {

  /**
   * The name callers give a resource's real records: the nil UUID. No row is stored under it; see
   * the class comment.
   */
  public static final UUID REAL = new UUID(0, 0);

  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  private UUID id;

  @Column(name = "resource_id", nullable = false, updatable = false)
  private UUID resourceId;

  @Column(nullable = false, updatable = false)
  private UUID dataset;

  @Column(name = "record_key", nullable = false)
  private String recordKey;

  @Column(nullable = false)
  private long position;

  @Column(nullable = false)
  private String data;

  /** The data as searches compare it: see {@link #searchable}. */
  @Setter(AccessLevel.NONE)
  @Column(nullable = false)
  private String search;

  public MockRecord(UUID resourceId, UUID dataset, String recordKey, long position, String data) {
    this.resourceId = resourceId;
    this.dataset = dataset;
    this.recordKey = recordKey;
    this.position = position;
    setData(data);
  }

  /** Changes the record's JSON, and the text searches compare with it. */
  public void setData(String data) {
    this.data = data;
    this.search = searchable(data);
  }

  /** Text as searches compare it: without accents and in lower case. */
  public static String searchable(String text) {
    return Normalizer.normalize(text, Normalizer.Form.NFD)
        .replaceAll("\\p{M}", "")
        .toLowerCase(Locale.ROOT);
  }
}
