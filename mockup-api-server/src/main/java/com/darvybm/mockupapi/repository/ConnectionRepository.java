package com.darvybm.mockupapi.repository;

import com.darvybm.mockupapi.model.entity.Connection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ConnectionRepository extends JpaRepository<Connection, UUID> {

  List<Connection> findAllByProjectIdOrderByCreatedAtAsc(UUID projectId);

  Optional<Connection> findByIdAndProjectId(UUID id, UUID projectId);

  long countByProjectId(UUID projectId);
}
