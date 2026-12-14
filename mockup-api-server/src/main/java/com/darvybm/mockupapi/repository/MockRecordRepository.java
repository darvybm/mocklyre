package com.darvybm.mockupapi.repository;

import com.darvybm.mockupapi.model.entity.MockRecord;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Records of resources, always of one dataset: {@link MockRecord#REAL} for the real ones, a
 * scenario's id for the records it keeps apart.
 */
public interface MockRecordRepository extends JpaRepository<MockRecord, UUID> {

  List<MockRecord> findAllByResourceIdAndDatasetOrderByPositionAsc(UUID resourceId, UUID dataset);

  Optional<MockRecord> findByResourceIdAndDatasetAndRecordKey(
      UUID resourceId, UUID dataset, String recordKey);

  boolean existsByResourceIdAndDatasetAndRecordKey(UUID resourceId, UUID dataset, String recordKey);

  long countByResourceIdAndDataset(UUID resourceId, UUID dataset);

  @Query(
      "select min(r.position) from MockRecord r"
          + " where r.resourceId = :resourceId and r.dataset = :dataset")
  Optional<Long> findFirstPosition(
      @Param("resourceId") UUID resourceId, @Param("dataset") UUID dataset);

  @Query(
      "select max(r.position) from MockRecord r"
          + " where r.resourceId = :resourceId and r.dataset = :dataset")
  Optional<Long> findLastPosition(
      @Param("resourceId") UUID resourceId, @Param("dataset") UUID dataset);

  @Query(
      "select r.recordKey from MockRecord r"
          + " where r.resourceId = :resourceId and r.dataset = :dataset")
  List<String> findKeys(@Param("resourceId") UUID resourceId, @Param("dataset") UUID dataset);

  /** Record counts per resource, as [resourceId, count] rows. */
  @Query(
      "select r.resourceId, count(r) from MockRecord r where r.resourceId in :ids"
          + " and r.dataset = :dataset group by r.resourceId")
  List<Object[]> countByResourceIds(
      @Param("ids") Collection<UUID> ids, @Param("dataset") UUID dataset);

  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query("delete from MockRecord r where r.resourceId = :resourceId and r.dataset = :dataset")
  int deleteAllByResource(@Param("resourceId") UUID resourceId, @Param("dataset") UUID dataset);

  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(
      "delete from MockRecord r where r.resourceId = :resourceId and r.dataset = :dataset"
          + " and r.recordKey in :keys")
  int deleteByKeys(
      @Param("resourceId") UUID resourceId,
      @Param("dataset") UUID dataset,
      @Param("keys") Collection<String> keys);

  /** Deletes a scenario's records, of every resource. */
  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query("delete from MockRecord r where r.dataset = :dataset")
  int deleteDataset(@Param("dataset") UUID dataset);
}
