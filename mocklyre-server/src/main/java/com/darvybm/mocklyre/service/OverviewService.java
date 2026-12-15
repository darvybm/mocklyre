package com.darvybm.mocklyre.service;

import com.darvybm.mocklyre.dto.response.ProjectOverviewResponse;
import com.darvybm.mocklyre.model.entity.Project;
import com.darvybm.mocklyre.model.entity.User;
import com.darvybm.mocklyre.repository.RequestLogRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * A project's overview: its traffic over the last 24 hours (see {@link RequestHours}), plus what
 * the overview needs that the other screens do not carry.
 */
@Service
@RequiredArgsConstructor
public class OverviewService {

  private static final int HOURS = RequestHours.HOURS;

  private final RequestLogRepository logs;
  private final RequestHours traffic;
  private final ProjectService projectService;
  private final Clock clock;

  public ProjectOverviewResponse overview(UUID projectId, User owner) {
    Project project = projectService.getOwnedProject(projectId, owner);
    // Saved first, so the requests of the last seconds count too.
    traffic.flush();
    Instant from =
        clock.instant().truncatedTo(ChronoUnit.HOURS).minus(HOURS - 1L, ChronoUnit.HOURS);
    List<Instant> hours =
        IntStream.range(0, HOURS).mapToObj(hour -> from.plus(hour, ChronoUnit.HOURS)).toList();
    List<Integer> ok = new ArrayList<>(Collections.nCopies(HOURS, 0));
    List<Integer> errors = new ArrayList<>(Collections.nCopies(HOURS, 0));
    List<RequestHours.Hour> lastDay = traffic.lastDay(projectId);
    for (RequestHours.Hour hour : lastDay) {
      ok.set(HOURS - 1 - hour.ago(), hour.ok());
      errors.set(HOURS - 1 - hour.ago(), hour.failed());
    }
    return new ProjectOverviewResponse(
        hours,
        ok,
        errors,
        traffic.p95OfLastDay(projectId),
        project.isDocsShared(),
        !lastDay.isEmpty() || logs.existsByProjectId(projectId));
  }
}
