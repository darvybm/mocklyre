package com.darvybm.mockupapi.repository;

import com.darvybm.mockupapi.model.entity.MockScenario;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MockScenarioRepository extends JpaRepository<MockScenario, UUID> {

  List<MockScenario> findAllByProjectIdOrderByCreatedAtDesc(UUID projectId);

  Optional<MockScenario> findByIdAndProjectId(UUID id, UUID projectId);

  Optional<MockScenario> findByProjectIdAndSlug(UUID projectId, String slug);

  Optional<MockScenario> findByProjectIdAndActiveTrue(UUID projectId);

  boolean existsByProjectIdAndSlug(UUID projectId, String slug);

  boolean existsByProjectIdAndSlugAndIdNot(UUID projectId, String slug, UUID id);

  long countByProjectId(UUID projectId);

  /** Switches off the project's active scenario, before another one is switched on. */
  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query("update MockScenario s set s.active = false where s.projectId = :projectId and s.active")
  int deactivateAll(@Param("projectId") UUID projectId);
}
