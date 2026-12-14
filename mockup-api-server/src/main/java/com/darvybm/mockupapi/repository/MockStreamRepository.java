package com.darvybm.mockupapi.repository;

import com.darvybm.mockupapi.model.entity.MockStream;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MockStreamRepository extends JpaRepository<MockStream, UUID> {

  List<MockStream> findAllByProjectIdOrderByCreatedAtAsc(UUID projectId);

  Optional<MockStream> findByIdAndProjectId(UUID id, UUID projectId);

  boolean existsByProjectIdAndPath(UUID projectId, String path);

  boolean existsByProjectIdAndPathAndIdNot(UUID projectId, String path, UUID id);

  long countByProjectId(UUID projectId);
}
