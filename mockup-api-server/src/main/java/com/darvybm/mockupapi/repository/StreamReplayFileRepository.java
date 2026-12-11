package com.darvybm.mockupapi.repository;

import com.darvybm.mockupapi.model.entity.StreamReplayFile;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface StreamReplayFileRepository extends JpaRepository<StreamReplayFile, UUID> {

  Optional<StreamReplayFile> findByIdAndStreamId(UUID id, UUID streamId);

  List<StreamReplayFile> findAllByStreamIdOrderByCreatedAtDesc(UUID streamId);

  /** The file's events, one {"t", "event"} per line. */
  @Query(value = "select content from stream_replay_files where id = :id", nativeQuery = true)
  Optional<String> findContent(@Param("id") UUID id);

  @Modifying(flushAutomatically = true)
  @Query(
      value = "update stream_replay_files set content = :content where id = :id",
      nativeQuery = true)
  int writeContent(@Param("id") UUID id, @Param("content") String content);
}
