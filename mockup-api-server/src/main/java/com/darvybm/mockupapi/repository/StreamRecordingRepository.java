package com.darvybm.mockupapi.repository;

import com.darvybm.mockupapi.model.entity.StreamRecording;
import com.darvybm.mockupapi.model.enums.StreamRecordingStatus;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface StreamRecordingRepository extends JpaRepository<StreamRecording, UUID> {

  List<StreamRecording> findAllByStreamIdOrderByStartedAtDesc(UUID streamId);

  Optional<StreamRecording> findByIdAndStreamId(UUID id, UUID streamId);

  List<StreamRecording> findAllByStatus(StreamRecordingStatus status);

  /** The recorded events, NDJSON of {"at", "event"}. */
  @Query(value = "select content from stream_recordings where id = :id", nativeQuery = true)
  Optional<String> findContent(@Param("id") UUID id);

  @Modifying(flushAutomatically = true)
  @Query(
      value = "update stream_recordings set content = :content where id = :id",
      nativeQuery = true)
  int writeContent(@Param("id") UUID id, @Param("content") String content);
}
