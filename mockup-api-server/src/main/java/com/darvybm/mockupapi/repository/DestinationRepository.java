package com.darvybm.mockupapi.repository;

import com.darvybm.mockupapi.model.entity.Destination;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface DestinationRepository extends JpaRepository<Destination, UUID> {

  List<Destination> findAllByProjectIdOrderByCreatedAtAsc(UUID projectId);

  List<Destination> findAllByStreamIdOrderByCreatedAtAsc(UUID streamId);

  List<Destination> findAllByResourceIdOrderByCreatedAtAsc(UUID resourceId);

  List<Destination> findAllByWebhookIdOrderByCreatedAtAsc(UUID webhookId);

  long countByStreamId(UUID streamId);

  long countByResourceId(UUID resourceId);

  long countByWebhookId(UUID webhookId);

  long countByConnectionId(UUID connectionId);

  @Query("select distinct d.projectId from Destination d")
  List<UUID> findProjectIds();

  /** Saves the count the runtime kept, without touching the destination's version. */
  @Modifying
  @Query("update Destination d set d.sentCount = :count where d.id = :id")
  int saveSentCount(@Param("id") UUID id, @Param("count") long count);
}
