package com.darvybm.mocklyre.repository;

import com.darvybm.mocklyre.model.entity.RequestLog;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface RequestLogRepository
    extends JpaRepository<RequestLog, UUID>, JpaSpecificationExecutor<RequestLog> {

  List<RequestLog> findTop500ByProjectIdOrderByHandledAtDesc(UUID projectId);

  /** The latest calls an endpoint received, newest first. */
  List<RequestLog> findByEndpointIdOrderByHandledAtDesc(
      UUID endpointId, org.springframework.data.domain.Pageable page);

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

  boolean existsByProjectId(UUID projectId);

  /** Requests per hour since {@code from}: the hour counted from it, answered fine or failed. */
  interface HourCount {
    int getHour();

    long getOk();

    long getErrors();
  }

  @Query(
      value =
          """
          SELECT CAST(FLOOR(EXTRACT(EPOCH FROM (handled_at - CAST(:from AS TIMESTAMPTZ))) / 3600)
                      AS INTEGER) AS hour,
                 COUNT(*) FILTER (WHERE status < 400) AS ok,
                 COUNT(*) FILTER (WHERE status >= 400) AS errors
          FROM request_logs
          WHERE project_id = :projectId AND handled_at >= :from
          GROUP BY 1
          """,
      nativeQuery = true)
  List<HourCount> countByHourSince(@Param("projectId") UUID projectId, @Param("from") Instant from);

  /** The latency under which 95 % of the requests since {@code from} were answered. */
  @Query(
      value =
          """
          SELECT PERCENTILE_DISC(0.95) WITHIN GROUP (ORDER BY duration_ms)
          FROM request_logs
          WHERE project_id = :projectId AND handled_at >= :from
          """,
      nativeQuery = true)
  @Nullable Long p95LatencySince(@Param("projectId") UUID projectId, @Param("from") Instant from);
}
