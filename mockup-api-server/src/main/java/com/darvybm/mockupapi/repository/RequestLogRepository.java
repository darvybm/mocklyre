package com.darvybm.mockupapi.repository;

import com.darvybm.mockupapi.model.entity.RequestLog;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface RequestLogRepository
    extends JpaRepository<RequestLog, UUID>, JpaSpecificationExecutor<RequestLog> {

  List<RequestLog> findTop500ByProjectIdOrderByHandledAtDesc(UUID projectId);

  Optional<RequestLog> findByIdAndProjectId(UUID id, UUID projectId);

  @Modifying
  @Query("delete from RequestLog log where log.projectId = :projectId")
  int deleteAllByProject(@Param("projectId") UUID projectId);

  /** Drops the project's logs older than {@code before} or beyond the newest {@code keep}. */
  @Modifying
  @Query(
      value =
          """
          DELETE FROM request_logs
          WHERE project_id = :projectId
            AND (handled_at < :before
                 OR id NOT IN (SELECT id FROM request_logs
                               WHERE project_id = :projectId
                               ORDER BY handled_at DESC
                               LIMIT :keep))
          """,
      nativeQuery = true)
  int prune(
      @Param("projectId") UUID projectId, @Param("before") Instant before, @Param("keep") int keep);

  /** What the usage report needs of each request an endpoint answered since {@code from}. */
  record UsageRow(
      UUID endpointId, UUID responseId, int status, long durationMs, Instant handledAt) {}

  @Query(
      """
      select new com.darvybm.mockupapi.repository.RequestLogRepository$UsageRow(
          log.endpointId, log.responseId, log.status, log.durationMs, log.handledAt)
      from RequestLog log
      where log.projectId = :projectId and log.endpointId is not null and log.handledAt >= :from
      """)
  List<UsageRow> findUsageSince(@Param("projectId") UUID projectId, @Param("from") Instant from);
}
