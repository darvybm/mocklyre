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

public interface MockRecordRepository extends JpaRepository<MockRecord, UUID> {

  List<MockRecord> findAllByResourceIdOrderByPositionAsc(UUID resourceId);

  Optional<MockRecord> findByResourceIdAndRecordKey(UUID resourceId, String recordKey);

  boolean existsByResourceIdAndRecordKey(UUID resourceId, String recordKey);

  long countByResourceId(UUID resourceId);

  @Query("select min(r.position) from MockRecord r where r.resourceId = :resourceId")
  Optional<Long> findFirstPosition(@Param("resourceId") UUID resourceId);

  @Query("select r.recordKey from MockRecord r where r.resourceId = :resourceId")
  List<String> findKeys(@Param("resourceId") UUID resourceId);

  /** Record counts per resource, as [resourceId, count] rows. */
  @Query(
      "select r.resourceId, count(r) from MockRecord r where r.resourceId in :ids"
          + " group by r.resourceId")
  List<Object[]> countByResourceIds(@Param("ids") Collection<UUID> ids);

  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query("delete from MockRecord r where r.resourceId = :resourceId")
  int deleteAllByResource(@Param("resourceId") UUID resourceId);

  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query("delete from MockRecord r where r.resourceId = :resourceId and r.recordKey in :keys")
  int deleteByKeys(@Param("resourceId") UUID resourceId, @Param("keys") Collection<String> keys);
}
