package com.darvybm.mockupapi.controller.api;

import com.darvybm.mockupapi.dto.response.UsageReportResponse;
import com.darvybm.mockupapi.security.CurrentUserProvider;
import com.darvybm.mockupapi.service.UsageService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Projects", description = "Mock APIs owned by the signed-in user")
@RestController
@RequiredArgsConstructor
public class UsageApiController {

  private final UsageService usageService;
  private final CurrentUserProvider currentUser;

  @Operation(
      summary = "Get the usage of a project's endpoints",
      description =
          "Requests per endpoint and day over the last days (1 to 30, UTC dates, today included),"
              + " counted from the inspector's logs, which are kept for 7 days.")
  @ProblemResponses({400, 404})
  @GetMapping("/api/projects/{projectId}/usage")
  public UsageReportResponse usage(
      @PathVariable UUID projectId, @RequestParam(defaultValue = "7") int days) {
    return usageService.report(projectId, days, currentUser.getCurrentUser());
  }
}
