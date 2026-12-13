package com.darvybm.mockupapi.service;

import com.darvybm.mockupapi.datagen.RecordGenerator;
import com.darvybm.mockupapi.dto.request.ScenarioCreateRequest;
import com.darvybm.mockupapi.dto.request.ScenarioUpdateRequest;
import com.darvybm.mockupapi.dto.response.ScenarioResponse;
import com.darvybm.mockupapi.dto.scenario.ScenarioData;
import com.darvybm.mockupapi.dto.scenario.ScenarioDataRequest;
import com.darvybm.mockupapi.dto.scenario.ScenarioEndpointOverride;
import com.darvybm.mockupapi.dto.scenario.ScenarioNetwork;
import com.darvybm.mockupapi.dto.scenario.ScenarioSequenceStep;
import com.darvybm.mockupapi.dto.scenario.ScenarioStreamOverride;
import com.darvybm.mockupapi.dto.scenario.ScenarioWebhookOverride;
import com.darvybm.mockupapi.exception.BusinessRuleException;
import com.darvybm.mockupapi.exception.ConflictException;
import com.darvybm.mockupapi.exception.InvalidField;
import com.darvybm.mockupapi.exception.InvalidFieldsException;
import com.darvybm.mockupapi.exception.ResourceNotFoundException;
import com.darvybm.mockupapi.model.entity.MockEndpoint;
import com.darvybm.mockupapi.model.entity.MockRecord;
import com.darvybm.mockupapi.model.entity.MockResource;
import com.darvybm.mockupapi.model.entity.MockScenario;
import com.darvybm.mockupapi.model.entity.MockStream;
import com.darvybm.mockupapi.model.entity.Project;
import com.darvybm.mockupapi.model.entity.ScenarioSequence;
import com.darvybm.mockupapi.model.entity.Snapshot;
import com.darvybm.mockupapi.model.entity.User;
import com.darvybm.mockupapi.model.enums.ScenarioAuth;
import com.darvybm.mockupapi.model.enums.ScenarioDataSource;
import com.darvybm.mockupapi.model.enums.ScenarioPreset;
import com.darvybm.mockupapi.model.enums.ScenarioTemplate;
import com.darvybm.mockupapi.repository.MockEndpointRepository;
import com.darvybm.mockupapi.repository.MockResourceRepository;
import com.darvybm.mockupapi.repository.MockScenarioRepository;
import com.darvybm.mockupapi.repository.MockStreamRepository;
import com.darvybm.mockupapi.repository.MockWebhookRepository;
import com.darvybm.mockupapi.repository.ScenarioSequenceRepository;
import com.darvybm.mockupapi.scenario.ScenarioJson;
import com.darvybm.mockupapi.stream.StreamsChangedEvent;
import com.darvybm.mockupapi.webhook.WebhooksChangedEvent;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The scenarios of a project. A scenario with data keeps records of its own, apart from the real
 * ones, in the dataset named by its id; they are made when the data part is saved.
 */
@Service
@RequiredArgsConstructor
public class ScenarioService {

  static final int MAX_LATENCY = 30_000;

  /** Records the bulk template makes for each resource, within what a resource keeps. */
  public static final int BULK_RECORDS = 5_000;

  static final int MAX_RATE_LIMIT = 10_000;
  static final int MAX_WEBHOOK_DELAY = 300_000;
  static final double MAX_SPEED = 100;

  private final MockScenarioRepository scenarios;
  private final ScenarioSequenceRepository sequences;
  private final MockResourceRepository resources;
  private final MockEndpointRepository endpoints;
  private final MockStreamRepository streams;
  private final MockWebhookRepository webhooks;
  private final ProjectService projectService;
  private final SnapshotService snapshotService;
  private final ResourceData data;
  private final RecordGenerator generator;
  private final ScenarioJson json;
  private final ApplicationEventPublisher events;
  private final Clock clock;

  @Transactional(readOnly = true)
  public List<ScenarioResponse> list(UUID projectId, User owner) {
    projectService.getOwnedProject(projectId, owner);
    return scenarios.findAllByProjectIdOrderByCreatedAtDesc(projectId).stream()
        .map(this::response)
        .toList();
  }

  @Transactional
  public ScenarioResponse create(UUID projectId, ScenarioCreateRequest request, User owner) {
    Project project = projectService.getOwnedProject(projectId, owner);
    String slug = request.slug().strip();
    if (scenarios.existsByProjectIdAndSlug(projectId, slug)) {
      throw slugTaken(slug);
    }
    if (scenarios.countByProjectId(projectId) >= MockScenario.MAX_PER_PROJECT) {
      throw new BusinessRuleException(
          "A project keeps at most " + MockScenario.MAX_PER_PROJECT + " scenarios");
    }
    MockScenario scenario = new MockScenario(projectId);
    scenario.setName(request.name().strip());
    scenario.setSlug(slug);
    scenario.setPreset(request.preset());
    scenario.setEndpointsJson("[]");
    scenario.setStreamsJson("[]");
    scenario.setWebhooksJson("[]");
    MockScenario saved = scenarios.saveAndFlush(scenario);
    applyPreset(project, saved, request.preset());
    return response(scenarios.saveAndFlush(saved));
  }

  @Transactional(readOnly = true)
  public ScenarioResponse get(UUID projectId, UUID id, User owner) {
    return response(owned(projectId, id, owner));
  }

  @Transactional
  public ScenarioResponse update(
      UUID projectId, UUID id, ScenarioUpdateRequest request, User owner) {
    MockScenario scenario = owned(projectId, id, owner);
    Project project = projectService.getOwnedProject(projectId, owner);
    String slug = request.slug().strip();
    if (scenarios.existsByProjectIdAndSlugAndIdNot(projectId, slug, id)) {
      throw slugTaken(slug);
    }
    List<InvalidField> problems = new ArrayList<>();
    checkNetwork(request.network(), problems);
    checkData(request.data(), problems);
    checkStreams(request.streams(), problems);
    checkWebhooks(request.webhooks(), problems);
    if (!problems.isEmpty()) {
      throw new InvalidFieldsException(problems);
    }

    scenario.setName(request.name().strip());
    scenario.setSlug(slug);
    ScenarioDataRequest wanted = request.data();
    ScenarioData had = json.data(scenario);
    if (wanted == null) {
      if (had != null) {
        // Deleted now, not trashed: the scenario may get records again under the same dataset.
        data.deleteDataset(projectId, scenario.dataset());
      }
      scenario.setDataJson(null);
    } else if (had == null || !had.madeFrom(wanted)) {
      scenario.setDataJson(json.write(materialize(project, scenario, wanted)));
    }
    scenario.setNetworkJson(json.write(request.network()));
    scenario.setAuth(request.auth());
    scenario.setIgnoreOwnChaos(request.ignoreOwnChaos());
    scenario.setEndpointsJson(json.write(knownEndpoints(projectId, request.endpoints())));
    scenario.setStreamsJson(json.write(knownStreams(projectId, request.streams())));
    scenario.setWebhooksJson(json.write(knownWebhooks(projectId, request.webhooks())));
    scenario.touch(clock.instant());
    MockScenario saved = scenarios.saveAndFlush(scenario);
    if (saved.isActive()) {
      changed(projectId);
    }
    return response(saved);
  }

  @Transactional
  public void delete(UUID projectId, UUID id, User owner) {
    MockScenario scenario = owned(projectId, id, owner);
    data.trashDataset(projectId, scenario.dataset());
    for (ScenarioSequence sequence : sequences.findAllByProjectIdOrderByCreatedAtAsc(projectId)) {
      List<ScenarioSequenceStep> steps = json.steps(sequence);
      if (steps.stream().anyMatch(step -> id.equals(step.scenarioId()))) {
        sequence.setStepsJson(
            json.write(
                steps.stream()
                    .map(step ->
                        id.equals(step.scenarioId())
                            ? new ScenarioSequenceStep(null, step.seconds())
                            : step)
                    .toList()));
        sequences.save(sequence);
      }
    }
    boolean wasActive = scenario.isActive();
    scenarios.delete(scenario);
    scenarios.flush();
    if (wasActive) {
      changed(projectId);
    }
  }

  /** Serves every request of the project with this scenario; switching by hand stops sequences. */
  @Transactional
  public ScenarioResponse activate(UUID projectId, UUID id, User owner) {
    owned(projectId, id, owner);
    stopSequences(projectId);
    setActive(projectId, id);
    return response(scenarios.findById(id).orElseThrow());
  }

  /** Serves the project as it is again; stops a running sequence. */
  @Transactional
  public void deactivate(UUID projectId, User owner) {
    projectService.getOwnedProject(projectId, owner);
    stopSequences(projectId);
    setActive(projectId, null);
  }

  /**
   * Makes a scenario the project's active one, or none; tells streams and webhooks when it changed.
   * Sequences use it at each step.
   */
  public boolean setActive(UUID projectId, @Nullable UUID scenarioId) {
    UUID before =
        scenarios.findByProjectIdAndActiveTrue(projectId).map(MockScenario::getId).orElse(null);
    if (Objects.equals(before, scenarioId)) {
      return false;
    }
    scenarios.deactivateAll(projectId);
    if (scenarioId != null) {
      scenarios
          .findByIdAndProjectId(scenarioId, projectId)
          .ifPresent(scenario -> {
            scenario.setActive(true);
            scenarios.saveAndFlush(scenario);
          });
    }
    changed(projectId);
    return true;
  }

  private void stopSequences(UUID projectId) {
    sequences
        .findFirstByProjectIdAndRunningTrue(projectId)
        .ifPresent(sequence -> {
          sequence.setRunning(false);
          sequence.setStartedAt(null);
          sequences.saveAndFlush(sequence);
        });
  }

  /** Streams and webhooks reload, as they follow the active scenario. */
  private void changed(UUID projectId) {
    events.publishEvent(new StreamsChangedEvent(projectId));
    events.publishEvent(new WebhooksChangedEvent(projectId));
  }

  private MockScenario owned(UUID projectId, UUID id, User owner) {
    projectService.getOwnedProject(projectId, owner);
    return scenarios
        .findByIdAndProjectId(id, projectId)
        .orElseThrow(() -> ResourceNotFoundException.of("Scenario", id));
  }

  private static ConflictException slugTaken(String slug) {
    return new ConflictException("Another scenario already uses the header value " + slug);
  }

  // Presets

  /** What a preset changes, as the scenario is first saved. */
  private void applyPreset(
      Project project, MockScenario scenario, @Nullable ScenarioPreset preset) {
    if (preset == null) {
      return;
    }
    ScenarioNetwork calm = ScenarioNetwork.CALM;
    switch (preset) {
      case EMPTY_DATA -> template(project, scenario, ScenarioTemplate.EMPTY);
      case BULK_DATA -> template(project, scenario, ScenarioTemplate.BULK);
      case SPARSE_DATA -> template(project, scenario, ScenarioTemplate.SPARSE);
      case SLOW_NETWORK -> scenario.setNetworkJson(json.write(calm.withLatency(1500, 1000)));
      case FLAKY_SERVER ->
          scenario.setNetworkJson(
              json.write(calm.withLatency(200, 800).withErrors(25, 502).withTimeouts(5)));
      case SERVER_DOWN -> scenario.setNetworkJson(json.write(calm.withErrors(100, 503)));
      case OFFLINE -> scenario.setNetworkJson(json.write(calm.withOffline(true)));
      case RATE_LIMITED -> scenario.setNetworkJson(json.write(calm.withRateLimit(10)));
      case LOGGED_OUT -> scenario.setAuth(ScenarioAuth.UNAUTHORIZED);
      case EXPIRED_TOKEN -> scenario.setAuth(ScenarioAuth.EXPIRED);
      case SALE_DAY -> {
        template(project, scenario, ScenarioTemplate.BULK);
        scenario.setNetworkJson(json.write(calm.withLatency(600, 900).withErrors(3, 503)));
        scenario.setStreamsJson(
            json.write(
                streams.findAllByProjectIdOrderByCreatedAtAsc(project.getId()).stream()
                    .map(stream -> new ScenarioStreamOverride(stream.getId(), false, 5, 0, 0, 0))
                    .toList()));
      }
    }
  }

  private void template(Project project, MockScenario scenario, ScenarioTemplate template) {
    scenario.setDataJson(
        json.write(
            materialize(
                project,
                scenario,
                new ScenarioDataRequest(ScenarioDataSource.TEMPLATE, template, null))));
  }

  // Data

  /** Makes the scenario's records anew from the choice, and says how many it holds. */
  private ScenarioData materialize(
      Project project, MockScenario scenario, ScenarioDataRequest request) {
    UUID projectId = project.getId();
    UUID dataset = scenario.dataset();
    List<MockResource> all = resources.findAllByProjectIdOrderByBasePathAsc(projectId);
    data.deleteDataset(projectId, dataset);
    int count = 0;
    switch (request.source()) {
      case SNAPSHOT -> {
        Snapshot snapshot =
            snapshotService.snapshotOf(projectId, Objects.requireNonNull(request.snapshotId()));
        for (MockResource resource : all) {
          count += snapshotService.copyInto(snapshot, resource, dataset);
        }
        return new ScenarioData(
            ScenarioDataSource.SNAPSHOT,
            null,
            snapshot.getId(),
            snapshot.getName(),
            all.size(),
            count);
      }
      case CURRENT -> {
        for (MockResource resource : all) {
          count += data.copy(resource, MockRecord.REAL, dataset, (Integer) null);
        }
        return new ScenarioData(ScenarioDataSource.CURRENT, null, null, null, all.size(), count);
      }
      case TEMPLATE -> {
        ScenarioTemplate template = Objects.requireNonNull(request.template());
        for (MockResource resource : template == ScenarioTemplate.BULK ? byReferences(all) : all) {
          count += templated(project, resource, dataset, template);
        }
        return new ScenarioData(
            ScenarioDataSource.TEMPLATE, template, null, null, all.size(), count);
      }
    }
    throw new IllegalStateException("Unknown data source " + request.source());
  }

  /** Fills a resource's records in the dataset from the template, and says how many it holds. */
  private int templated(
      Project project, MockResource resource, UUID dataset, ScenarioTemplate template) {
    return switch (template) {
      case EMPTY -> data.replaceAll(resource, dataset, List.of());
      case SINGLE -> data.copy(resource, MockRecord.REAL, dataset, 1);
      case BULK -> {
        RecordGenerator.Batch batch =
            generator.batch(
                data.fields(resource),
                project.getSettings().getDataLocale(),
                data.idsOf(project.getId(), dataset),
                resource.getIdField(),
                Math.min(BULK_RECORDS, data.maxRecords()));
        yield data.replaceAll(
            resource,
            dataset,
            Stream.generate(batch::next)
                .limit(Math.min(BULK_RECORDS, data.maxRecords()))
                .iterator());
      }
      case SPARSE -> {
        List<String> optional =
            data.fields(resource).stream()
                .filter(field -> !field.required() && !field.name().equals(resource.getIdField()))
                .map(field -> field.name())
                .toList();
        yield data.copy(
            resource,
            MockRecord.REAL,
            dataset,
            record -> {
              Map<String, Object> sparse = new LinkedHashMap<>(record);
              optional.forEach(name -> sparse.put(name, null));
              return sparse;
            });
      }
    };
  }

  /**
   * Resources in an order where the ones others point to come first, so generated references find
   * ids to point to. Cycles keep their base path order.
   */
  private List<MockResource> byReferences(List<MockResource> all) {
    Set<String> paths = new HashSet<>();
    all.forEach(resource -> paths.add(resource.getBasePath()));
    List<MockResource> left = new ArrayList<>(all);
    List<MockResource> ordered = new ArrayList<>(all.size());
    Set<String> done = new HashSet<>();
    while (!left.isEmpty()) {
      MockResource next =
          left.stream()
              .filter(resource ->
                  data.fields(resource).stream()
                      .map(field -> field.references())
                      .filter(Objects::nonNull)
                      .filter(paths::contains)
                      .filter(path -> !path.equals(resource.getBasePath()))
                      .allMatch(done::contains))
              .findFirst()
              .orElse(left.getFirst());
      left.remove(next);
      ordered.add(next);
      done.add(next.getBasePath());
    }
    return ordered;
  }

  // Checks

  private static void checkNetwork(@Nullable ScenarioNetwork network, List<InvalidField> problems) {
    if (network == null) {
      return;
    }
    range(problems, "network.latencyMs", network.latencyMs(), 0, MAX_LATENCY);
    range(problems, "network.jitterMs", network.jitterMs(), 0, MAX_LATENCY);
    rate(problems, "network.errorRate", network.errorRate());
    rate(problems, "network.timeoutRate", network.timeoutRate());
    range(problems, "network.errorStatus", network.errorStatus(), 400, 599);
    Integer limit = network.rateLimitPerMinute();
    if (limit != null) {
      range(problems, "network.rateLimitPerMinute", limit, 1, MAX_RATE_LIMIT);
    }
  }

  private static void checkData(
      @Nullable ScenarioDataRequest request, List<InvalidField> problems) {
    if (request == null) {
      return;
    }
    if (request.source() == ScenarioDataSource.TEMPLATE && request.template() == null) {
      problems.add(new InvalidField("data.template", "must be set for a template"));
    }
    if (request.source() == ScenarioDataSource.SNAPSHOT && request.snapshotId() == null) {
      problems.add(new InvalidField("data.snapshotId", "must be set for a snapshot"));
    }
  }

  private static void checkStreams(
      List<ScenarioStreamOverride> overrides, List<InvalidField> problems) {
    for (int i = 0; i < overrides.size(); i++) {
      ScenarioStreamOverride override = overrides.get(i);
      String at = "streams[" + i + "].";
      if (!(override.speed() > 0 && override.speed() <= MAX_SPEED)) {
        problems.add(new InvalidField(at + "speed", "must be above 0 and at most 100"));
      }
      rate(problems, at + "dropRate", override.dropRate());
      rate(problems, at + "duplicateRate", override.duplicateRate());
      rate(problems, at + "disorderRate", override.disorderRate());
    }
  }

  private static void checkWebhooks(
      List<ScenarioWebhookOverride> overrides, List<InvalidField> problems) {
    for (int i = 0; i < overrides.size(); i++) {
      ScenarioWebhookOverride override = overrides.get(i);
      String at = "webhooks[" + i + "].";
      range(problems, at + "delayMs", override.delayMs(), 0, MAX_WEBHOOK_DELAY);
      rate(problems, at + "duplicateRate", override.duplicateRate());
      rate(problems, at + "disorderRate", override.disorderRate());
    }
  }

  private static void range(
      List<InvalidField> problems, String field, int value, int min, int max) {
    if (value < min || value > max) {
      problems.add(new InvalidField(field, "must be between " + min + " and " + max));
    }
  }

  private static void rate(List<InvalidField> problems, String field, double value) {
    if (!(value >= 0 && value <= 100)) {
      problems.add(new InvalidField(field, "must be between 0 and 100"));
    }
  }

  // Overrides of things that no longer exist are dropped.

  private List<ScenarioEndpointOverride> knownEndpoints(
      UUID projectId, List<ScenarioEndpointOverride> overrides) {
    return overrides.stream()
        .filter(override ->
            endpoints
                .findByIdAndProjectId(override.endpointId(), projectId)
                .map(MockEndpoint::getResponses)
                .filter(responses ->
                    responses.stream()
                        .anyMatch(response -> response.getId().equals(override.responseId())))
                .isPresent())
        .toList();
  }

  private List<ScenarioStreamOverride> knownStreams(
      UUID projectId, List<ScenarioStreamOverride> overrides) {
    Set<UUID> ids = new HashSet<>();
    streams.findAllByProjectIdOrderByCreatedAtAsc(projectId).stream()
        .map(MockStream::getId)
        .forEach(ids::add);
    return overrides.stream().filter(override -> ids.contains(override.streamId())).toList();
  }

  private List<ScenarioWebhookOverride> knownWebhooks(
      UUID projectId, List<ScenarioWebhookOverride> overrides) {
    Set<UUID> ids = new HashSet<>();
    webhooks
        .findAllByProjectIdOrderByCreatedAtAsc(projectId)
        .forEach(webhook -> ids.add(webhook.getId()));
    return overrides.stream().filter(override -> ids.contains(override.webhookId())).toList();
  }

  ScenarioResponse response(MockScenario scenario) {
    return new ScenarioResponse(
        scenario.getId(),
        scenario.getName(),
        scenario.getSlug(),
        scenario.isActive(),
        scenario.getPreset(),
        scenario.getCreatedAt(),
        scenario.getUpdatedAt(),
        json.data(scenario),
        json.network(scenario),
        scenario.getAuth(),
        scenario.isIgnoreOwnChaos(),
        json.endpoints(scenario),
        json.streams(scenario),
        json.webhooks(scenario));
  }
}
