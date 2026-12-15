package com.darvybm.mocklyre.repository;

import com.darvybm.mocklyre.model.entity.MockResource;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MockResourceRepository extends JpaRepository<MockResource, UUID> {

  List<MockResource> findAllByProjectIdOrderByBasePathAsc(UUID projectId);

  Optional<MockResource> findByIdAndProjectId(UUID id, UUID projectId);

  Optional<MockResource> findByProjectIdAndBasePath(UUID projectId, String basePath);

  /** The id of the resource at a path. */
  @Query("select r.id from MockResource r where r.projectId = :projectId and r.basePath = :path")
  Optional<UUID> findIdByPath(@Param("projectId") UUID projectId, @Param("path") String path);

  /** The resource, to change it too: nobody else does until the transaction ends. */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  Optional<MockResource> findLockedByIdAndProjectId(UUID id, UUID projectId);

  boolean existsByProjectIdAndBasePath(UUID projectId, String basePath);

  boolean existsByProjectIdAndBasePathAndIdNot(UUID projectId, String basePath, UUID id);

  long countByProjectId(UUID projectId);
}
