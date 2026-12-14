package com.darvybm.mocklyre.controller.api;

import com.darvybm.mocklyre.dto.request.TemplateProjectRequest;
import com.darvybm.mocklyre.dto.response.ImportResponse;
import com.darvybm.mocklyre.dto.response.TemplateSummary;
import com.darvybm.mocklyre.security.CurrentUserProvider;
import com.darvybm.mocklyre.template.ProjectTemplates;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Templates", description = "Ready-made projects and pieces to start from")
@RestController
@RequiredArgsConstructor
public class TemplateApiController {

  private final ProjectTemplates templates;
  private final CurrentUserProvider currentUser;

  @Operation(
      summary = "List the templates",
      description =
          "The ones that come with Mocklyre, by title. With kind, only those offered there:"
              + " project, resource, endpoint, stream, webhook or scenario.")
  @GetMapping("/api/templates")
  public List<TemplateSummary> listTemplates(
      @RequestParam(required = false) @Nullable String kind) {
    return templates.list(kind);
  }

  @Operation(
      summary = "Create a project from a template",
      description =
          "With the values the template asks for; one left out takes its default. The project is"
              + " named after the template's, with a number when the name is taken, and the"
              + " answer is the one of importing it.")
  @ProblemResponses({400, 403, 404, 409})
  @PostMapping("/api/templates/{templateId}/projects")
  public ImportResponse createFromTemplate(
      @PathVariable String templateId, @Valid @RequestBody TemplateProjectRequest request) {
    return templates.createProject(templateId, request, currentUser.getCurrentUser());
  }

  @Operation(
      summary = "Add a template to a project",
      description =
          "Creates the template's pieces in the project, with the values it asks for; one left out"
              + " takes its default. A piece whose path or name is taken comes in as a copy, and"
              + " the project's settings stay as they are. The answer is the one of importing.")
  @ProblemResponses({400, 403, 404})
  @PostMapping("/api/projects/{projectId}/templates/{templateId}")
  public ImportResponse addTemplate(
      @PathVariable UUID projectId,
      @PathVariable String templateId,
      @Valid @RequestBody TemplateProjectRequest request) {
    return templates.addToProject(projectId, templateId, request, currentUser.getCurrentUser());
  }
}
