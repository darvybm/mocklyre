package com.darvybm.mockupapi.repository;

import com.darvybm.mockupapi.model.entity.MockResource;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MockResourceRepository extends JpaRepository<MockResource, UUID> {

  List<MockResource> findAllByProjectIdOrderByBasePathAsc(UUID projectId);

  Optional<MockResource> findByIdAndProjectId(UUID id, UUID projectId);

  Optional<MockResource> findByProjectIdAndBasePath(UUID projectId, String basePath);

  boolean existsByProjectIdAndBasePath(UUID projectId, String basePath);

  boolean existsByProjectIdAndBasePathAndIdNot(UUID projectId, String basePath, UUID id);

  long countByProjectId(UUID projectId);
}
