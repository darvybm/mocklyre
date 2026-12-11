package com.darvybm.mockupapi.repository;

import com.darvybm.mockupapi.model.entity.SnapshotData;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SnapshotDataRepository extends JpaRepository<SnapshotData, UUID> {}
