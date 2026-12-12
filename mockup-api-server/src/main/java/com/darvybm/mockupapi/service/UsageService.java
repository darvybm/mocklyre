package com.darvybm.mockupapi.service;

import com.darvybm.mockupapi.dto.response.UsageReportResponse;
import com.darvybm.mockupapi.dto.response.UsageReportResponse.EndpointUsage;
import com.darvybm.mockupapi.dto.response.UsageReportResponse.ResponseCount;
import com.darvybm.mockupapi.exception.BadRequestException;
import com.darvybm.mockupapi.model.entity.MockEndpoint;
import com.darvybm.mockupapi.model.entity.User;
import com.darvybm.mockupapi.repository.MockEndpointRepository;
import com.darvybm.mockupapi.service.EndpointUsageStore.Row;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Usage of a project's endpoints per day, from the counters kept for each request answered. Days
 * are UTC dates, today included; counters go back {@value #MAX_DAYS} days.
 */
@Service
@RequiredArgsConstructor
public class UsageService {

  public static final int MAX_DAYS = 30;

  private final EndpointUsageStore usage;
  private final MockEndpointRepository endpoints;
  private final ProjectService projectService;
  private final Clock clock;

  @Transactional(readOnly = true)
  public UsageReportResponse report(UUID projectId, int days, User owner) {
    if (days < 1 || days > MAX_DAYS) {
      throw new BadRequestException("days must be between 1 and " + MAX_DAYS);
    }
    projectService.getOwnedProject(projectId, owner);
    LocalDate today = LocalDate.now(clock.withZone(ZoneOffset.UTC));
    LocalDate first = today.minusDays(days - 1L);
    List<LocalDate> dates = Stream.iterate(first, day -> day.plusDays(1)).limit(days).toList();

    Map<UUID, List<Row>> byEndpoint =
        usage.since(projectId, first).stream().collect(Collectors.groupingBy(Row::endpointId));

    List<EndpointUsage> report =
        endpoints.findAllByProjectId(projectId, Pageable.unpaged()).stream()
            .map(endpoint ->
                usage(endpoint, byEndpoint.getOrDefault(endpoint.getId(), List.of()), first, days))
            .toList();
    return new UsageReportResponse(dates, report);
  }

  private static EndpointUsage usage(
      MockEndpoint endpoint, List<Row> rows, LocalDate first, int days) {
    int[] daily = new int[days];
    Map<UUID, Integer> perResponse = new HashMap<>();
    int requests = 0;
    int errors = 0;
    long latency = 0;
    for (Row row : rows) {
      long index = ChronoUnit.DAYS.between(first, row.day());
      if (index >= 0 && index < days) {
        daily[(int) index] += row.requests();
      }
      perResponse.merge(row.responseId(), row.requests(), Integer::sum);
      requests += row.requests();
      errors += row.errors();
      latency += row.latencyMs();
    }
    List<ResponseCount> responses =
        endpoint.getResponses().stream()
            .map(response ->
                new ResponseCount(response.getId(), perResponse.getOrDefault(response.getId(), 0)))
            .toList();
    return new EndpointUsage(
        endpoint.getId(),
        Arrays.stream(daily).boxed().toList(),
        requests,
        errors,
        requests == 0 ? 0 : Math.round((float) latency / requests),
        responses);
  }
}
