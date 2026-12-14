package com.darvybm.mocklyre.repository;

import com.darvybm.mocklyre.model.entity.ScenarioSequence;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ScenarioSequenceRepository extends JpaRepository<ScenarioSequence, UUID> {

  List<ScenarioSequence> findAllByProjectIdOrderByCreatedAtAsc(UUID projectId);

  Optional<ScenarioSequence> findByIdAndProjectId(UUID id, UUID projectId);

  Optional<ScenarioSequence> findFirstByProjectIdAndRunningTrue(UUID projectId);

  List<ScenarioSequence> findAllByRunningTrue();

  long countByProjectId(UUID projectId);
}
