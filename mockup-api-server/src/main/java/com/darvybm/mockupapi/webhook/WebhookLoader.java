package com.darvybm.mockupapi.webhook;

import com.darvybm.mockupapi.dto.scenario.ScenarioWebhookOverride;
import com.darvybm.mockupapi.dto.webhook.WebhookChaos;
import com.darvybm.mockupapi.dto.webhook.WebhookDeliverySettings;
import com.darvybm.mockupapi.dto.webhook.WebhookTrigger;
import com.darvybm.mockupapi.engine.Resolution.ProjectContext;
import com.darvybm.mockupapi.engine.WireNames;
import com.darvybm.mockupapi.model.entity.MockRecord;
import com.darvybm.mockupapi.model.entity.MockResource;
import com.darvybm.mockupapi.model.entity.MockScenario;
import com.darvybm.mockupapi.model.entity.MockWebhook;
import com.darvybm.mockupapi.model.entity.Project;
import com.darvybm.mockupapi.repository.MockResourceRepository;
import com.darvybm.mockupapi.repository.MockStreamRepository;
import com.darvybm.mockupapi.repository.MockWebhookRepository;
import com.darvybm.mockupapi.repository.ProjectRepository;
import com.darvybm.mockupapi.scenario.ScenarioJson;
import com.darvybm.mockupapi.scenario.ScenarioLookup;
import com.darvybm.mockupapi.service.ResourceData;
import com.darvybm.mockupapi.stream.StreamJson;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** What the live side reads of a project's webhooks, in one short transaction. */
@Component
@RequiredArgsConstructor
public class WebhookLoader {

  private final MockWebhookRepository webhooks;
  private final ProjectRepository projects;
  private final MockResourceRepository resources;
  private final MockStreamRepository streams;
  private final ResourceData data;
  private final StreamJson streamJson;
  private final WebhookJson json;
  private final ScenarioLookup scenarioLookup;
  private final ScenarioJson scenarioJson;

  @Transactional(readOnly = true)
  public List<UUID> projectsWithWebhooks() {
    return webhooks.findAll().stream().map(MockWebhook::getProjectId).distinct().toList();
  }

  /** A project's webhooks now; empty when the project is gone. */
  @Transactional(readOnly = true)
  public Optional<List<WebhookSetup>> project(UUID projectId) {
    Project project = projects.findById(projectId).orElse(null);
    if (project == null) {
      return Optional.empty();
    }
    ProjectContext context = ProjectContext.of(project);
    WireNames names = new WireNames(project.getSettings().getNamingConvention());
    List<MockResource> all = resources.findAllByProjectIdOrderByBasePathAsc(projectId);
    // Webhooks follow the project's active scenario: its records and what it changes in each.
    Optional<MockScenario> active = scenarioLookup.active(projectId);
    UUID dataset = active.map(scenarioLookup::dataset).orElse(MockRecord.REAL);
    Map<UUID, ScenarioWebhookOverride> overrides = new HashMap<>();
    active.ifPresent(scenario ->
        scenarioJson
            .webhooks(scenario)
            .forEach(override -> overrides.put(override.webhookId(), override)));
    boolean ignoreOwn = active.map(MockScenario::isIgnoreOwnChaos).orElse(false);
    List<WebhookSetup> setups = new ArrayList<>();
    for (MockWebhook webhook : webhooks.findAllByProjectIdOrderByCreatedAtAsc(projectId)) {
      WebhookTrigger trigger = json.trigger(webhook);
      UUID resourceId =
          trigger instanceof WebhookTrigger.Resource resource
              ? all.stream()
                  .filter(candidate -> candidate.getBasePath().equals(resource.resourcePath()))
                  .map(MockResource::getId)
                  .findFirst()
                  .orElse(null)
              : null;
      setups.add(
          new WebhookSetup(
              webhook.getId(),
              projectId,
              project.getPublicId(),
              context,
              webhook.getName(),
              webhook.getUrl(),
              webhook.getStatus(),
              webhook.getControlKey(),
              trigger,
              json.content(webhook),
              ignoreOwn ? withoutWait(json.delivery(webhook)) : json.delivery(webhook),
              json.signature(webhook),
              ignoreOwn ? WebhookChaos.NONE : json.chaos(webhook),
              resourceId,
              names,
              dataset,
              overrides.get(webhook.getId())));
    }
    return Optional.of(setups);
  }

  /** The same delivery without its own wait, while the active scenario leaves it out. */
  private static WebhookDeliverySettings withoutWait(WebhookDeliverySettings delivery) {
    return new WebhookDeliverySettings(
        delivery.method(), 0, 0, delivery.timeoutMs(), delivery.retries());
  }

  /**
   * The data a send by hand carries: a record of the resource, the stream's sample (of the type it
   * listens to, when it has one), the schedule's period or what the webhook keeps for it.
   */
  @Transactional(readOnly = true)
  @SuppressWarnings("unchecked")
  public Map<String, Object> manualData(WebhookSetup setup) {
    return switch (setup.trigger()) {
      case WebhookTrigger.Resource resource -> {
        MockResource found =
            setup.resourceId() == null ? null : resources.findById(setup.resourceId()).orElse(null);
        List<Map<String, Object>> records =
            found == null ? List.of() : data.records(found, setup.dataset());
        if (records.isEmpty()) {
          yield Map.of();
        }
        Object record = records.get(ThreadLocalRandom.current().nextInt(records.size()));
        yield setup.names().out(record) instanceof Map<?, ?> map
            ? (Map<String, Object>) map
            : Map.of();
      }
      case WebhookTrigger.Stream stream ->
          streams
              .findById(stream.streamId())
              .map(found -> {
                Map<String, Object> typed =
                    stream.eventType() == null
                        ? null
                        : streamJson.noticeSamples(found).get(stream.eventType());
                return typed != null ? typed : streamJson.sample(found);
              })
              .orElse(Map.of());
      case WebhookTrigger.Schedule schedule -> Map.of("everySeconds", schedule.everySeconds());
      case WebhookTrigger.Manual manual -> setup.content().manualData();
    };
  }
}
