package com.darvybm.mocklyre.model.entity;

import com.darvybm.mocklyre.model.enums.ResourceOperation;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.Table;
import java.util.Arrays;
import java.util.Collection;
import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.jspecify.annotations.Nullable;

/**
 * A collection of records a project's mock API serves with CRUD routes under its base path. The
 * fields are kept as JSON (see ResourceService); the records live in their own table.
 */
@Getter
@Setter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Entity
@EntityListeners(RoutesChangeListener.class)
@Table(name = "resources")
public class MockResource extends BaseEntity {

  public static final int DEFAULT_PAGE_SIZE = 20;
  public static final int DEFAULT_MAX_PAGE_SIZE = 100;
  public static final int MAX_PAGE_SIZE = 1000;
  public static final int MAX_DELAY_MS = 10_000;
  public static final int DEFAULT_FAILURE_STATUS = 503;

  @Column(name = "project_id", nullable = false, updatable = false)
  private UUID projectId;

  @Column(nullable = false, length = 100)
  private String name;

  @Column(length = 40)
  private @Nullable String icon;

  @Column(name = "base_path", nullable = false)
  private String basePath;

  @Column(name = "id_field", nullable = false, length = 60)
  private String idField;

  /** JSON array of the fields. */
  @Column(name = "fields", nullable = false)
  private String fieldsJson;

  /** The operations it answers, comma separated. */
  @Column(name = "operations", nullable = false, length = 60)
  private String operationList;

  @Column(name = "default_page_size", nullable = false)
  private int defaultPageSize = DEFAULT_PAGE_SIZE;

  @Column(name = "max_page_size", nullable = false)
  private int maxPageSize = DEFAULT_MAX_PAGE_SIZE;

  /** Shortest latency of its routes in ms; null, with the longest, for the project's default. */
  @Column(name = "delay_min_ms")
  private @Nullable Integer delayMinMs;

  /** Longest latency of its routes in ms: each call waits a random time in between. */
  @Column(name = "delay_max_ms")
  private @Nullable Integer delayMaxMs;

  /** Share of calls, 0 to 100, that answer {@link #failureStatusCode} instead. */
  @Column(name = "failure_rate", nullable = false)
  private int failureRate;

  @Column(name = "failure_status_code", nullable = false)
  private int failureStatusCode = DEFAULT_FAILURE_STATUS;

  /**
   * The dataset that holds the real records. It changes when all of them are replaced at once: the
   * new records are written to a fresh dataset and this moves to it (see ResourceData).
   */
  @Column(name = "live_dataset", nullable = false)
  private UUID liveDataset = UUID.randomUUID();

  /** JSON of the resource's own list format (ListFormat); null follows the project. */
  @Column(name = "list_format")
  private @Nullable String listFormatJson;

  public MockResource(UUID projectId) {
    this.projectId = projectId;
  }

  public Set<ResourceOperation> getOperations() {
    if (operationList == null || operationList.isBlank()) {
      return EnumSet.noneOf(ResourceOperation.class);
    }
    return Arrays.stream(operationList.split(","))
        .map(ResourceOperation::valueOf)
        .collect(Collectors.toCollection(() -> EnumSet.noneOf(ResourceOperation.class)));
  }

  /** Empty leaves the resource without routes: it only holds data, which endpoints read. */
  public void setOperations(Collection<ResourceOperation> operations) {
    EnumSet<ResourceOperation> set = EnumSet.noneOf(ResourceOperation.class);
    set.addAll(operations);
    this.operationList = set.stream().map(Enum::name).collect(Collectors.joining(","));
  }
}
