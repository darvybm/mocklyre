package com.darvybm.mocklyre.repository;

import com.darvybm.mocklyre.model.entity.Project;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ProjectRepository extends JpaRepository<Project, UUID> {

  Page<Project> findAllByOwnerId(UUID ownerId, Pageable pageable);

  List<Project> findAllByOwnerId(UUID ownerId);

  Optional<Project> findByIdAndOwnerId(UUID id, UUID ownerId);

  Optional<Project> findByPublicId(String publicId);

  boolean existsByPublicId(String publicId);

  /**
   * The id, when the project exists and is not being deleted; it then cannot be until the
   * transaction ends. Whatever refers to a project takes this same hold when it is saved, and would
   * wait for the delete only to fail.
   */
  @Query(
      value = "SELECT id FROM projects WHERE id = :id FOR KEY SHARE SKIP LOCKED",
      nativeQuery = true)
  Optional<UUID> holdId(@Param("id") UUID id);

  boolean existsByOwnerIdAndNameIgnoreCase(UUID ownerId, String name);

  boolean existsByOwnerIdAndNameIgnoreCaseAndIdNot(UUID ownerId, String name, UUID id);
}
