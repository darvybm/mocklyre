package com.darvybm.mockupapi.repository;

import com.darvybm.mockupapi.model.entity.Snapshot;
import com.darvybm.mockupapi.model.enums.SnapshotKind;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SnapshotRepository extends JpaRepository<Snapshot, UUID> {

  List<Snapshot> findAllByProjectIdOrderByCreatedAtDesc(UUID projectId);

  List<Snapshot> findAllByProjectIdAndKindOrderByCreatedAtDesc(UUID projectId, SnapshotKind kind);

  Optional<Snapshot> findByIdAndProjectId(UUID id, UUID projectId);

  long countByProjectId(UUID projectId);
}
