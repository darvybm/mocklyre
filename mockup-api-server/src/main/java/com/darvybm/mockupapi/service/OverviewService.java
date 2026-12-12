package com.darvybm.mockupapi.service;

import com.darvybm.mockupapi.dto.response.ProjectOverviewResponse;
import com.darvybm.mockupapi.model.entity.Project;
import com.darvybm.mockupapi.model.entity.User;
import com.darvybm.mockupapi.repository.RequestLogRepository;
import com.darvybm.mockupapi.repository.RequestLogRepository.HourCount;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * A project's overview: its traffic over the last 24 hours, counted from the inspector's logs in
 * the database, plus what the overview needs that the other screens do not carry.
 */
@Service
@RequiredArgsConstructor
public class OverviewService {

  static final int HOURS = 24;

  private final RequestLogRepository logs;
  private final ProjectService projectService;
  private final Clock clock;

  @Transactional(readOnly = true)
  public ProjectOverviewResponse overview(UUID projectId, User owner) {
    Project project = projectService.getOwnedProject(projectId, owner);
    Instant from =
        clock.instant().truncatedTo(ChronoUnit.HOURS).minus(HOURS - 1L, ChronoUnit.HOURS);
    List<Instant> hours =
        IntStream.range(0, HOURS).mapToObj(hour -> from.plus(hour, ChronoUnit.HOURS)).toList();
    List<Integer> ok = new ArrayList<>(Collections.nCopies(HOURS, 0));
    List<Integer> errors = new ArrayList<>(Collections.nCopies(HOURS, 0));
    for (HourCount count : logs.countByHourSince(projectId, from)) {
      int hour = count.getHour();
      if (hour >= 0 && hour < HOURS) {
        ok.set(hour, Math.toIntExact(count.getOk()));
        errors.set(hour, Math.toIntExact(count.getErrors()));
      }
    }
    @Nullable Long p95 = logs.p95LatencySince(projectId, from);
    return new ProjectOverviewResponse(
        hours,
        ok,
        errors,
        p95 == null ? null : Math.toIntExact(p95),
        project.isDocsShared(),
        logs.existsByProjectId(projectId));
  }
}
