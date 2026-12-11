package com.darvybm.mockupapi.repository;

import com.darvybm.mockupapi.model.entity.AccessToken;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AccessTokenRepository extends JpaRepository<AccessToken, UUID> {

  List<AccessToken> findByUserIdOrderByCreatedAtDesc(UUID userId);

  Optional<AccessToken> findByIdAndUserId(UUID id, UUID userId);

  long countByUserId(UUID userId);

  @EntityGraph(attributePaths = "user")
  Optional<AccessToken> findByTokenHash(String tokenHash);

  /** Records a use without touching the row's version, so it never conflicts with an edit. */
  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query("update AccessToken t set t.lastUsedAt = :usedAt where t.id = :id")
  void markUsed(@Param("id") UUID id, @Param("usedAt") Instant usedAt);
}
