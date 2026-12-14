package com.darvybm.mockupapi.controller.api;

import com.darvybm.mockupapi.dto.response.ProjectOverviewResponse;
import com.darvybm.mockupapi.security.CurrentUserProvider;
import com.darvybm.mockupapi.service.OverviewService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Projects", description = "Mock APIs owned by the signed-in user")
@RestController
@RequiredArgsConstructor
public class OverviewApiController {

  private final OverviewService overviewService;
  private final CurrentUserProvider currentUser;

  @Operation(
      summary = "Get a project's overview",
      description =
          "Requests per hour over the last 24 hours (UTC hours, the current one included), the"
              + " latency of 95 % of them, whether its docs are shared and whether the mock has"
              + " answered anything yet.")
  @ProblemResponses({400, 404})
  @GetMapping("/api/projects/{projectId}/overview")
  public ProjectOverviewResponse getProjectOverview(@PathVariable UUID projectId) {
    return overviewService.overview(projectId, currentUser.getCurrentUser());
  }
}
