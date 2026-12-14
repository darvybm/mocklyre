package com.darvybm.mockupapi.repository;

import com.darvybm.mockupapi.model.entity.MockWebhook;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MockWebhookRepository extends JpaRepository<MockWebhook, UUID> {

  List<MockWebhook> findAllByProjectIdOrderByCreatedAtAsc(UUID projectId);

  Optional<MockWebhook> findByIdAndProjectId(UUID id, UUID projectId);

  long countByProjectId(UUID projectId);
}
