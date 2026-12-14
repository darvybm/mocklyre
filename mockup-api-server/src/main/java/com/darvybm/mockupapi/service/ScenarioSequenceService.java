package com.darvybm.mockupapi.service;

import com.darvybm.mockupapi.dto.request.ScenarioSequenceRequest;
import com.darvybm.mockupapi.dto.response.ScenarioSequenceResponse;
import com.darvybm.mockupapi.dto.scenario.ScenarioSequenceStep;
import com.darvybm.mockupapi.exception.BusinessRuleException;
import com.darvybm.mockupapi.exception.InvalidField;
import com.darvybm.mockupapi.exception.InvalidFieldsException;
import com.darvybm.mockupapi.exception.ResourceNotFoundException;
import com.darvybm.mockupapi.model.entity.MockScenario;
import com.darvybm.mockupapi.model.entity.ScenarioSequence;
import com.darvybm.mockupapi.model.entity.User;
import com.darvybm.mockupapi.repository.MockScenarioRepository;
import com.darvybm.mockupapi.repository.ScenarioSequenceRepository;
import com.darvybm.mockupapi.scenario.ScenarioJson;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Sequences of scenarios. A running sequence decides the project's active scenario; where it is
 * comes from when it started, so it goes on after a restart. {@link ScenarioSequenceRunner} brings
 * the active scenario in line at each step.
 */
@Service
@RequiredArgsConstructor
public class ScenarioSequenceService {

  private final ScenarioSequenceRepository sequences;
  private final MockScenarioRepository scenarios;
  private final ScenarioService scenarioService;
  private final ProjectService projectService;
  private final ScenarioJson json;
  private final Clock clock;

  @Transactional
  public List<ScenarioSequenceResponse> list(UUID projectId, User owner) {
    projectService.getOwnedProject(projectId, owner);
    sync(projectId);
    return sequences.findAllByProjectIdOrderByCreatedAtAsc(projectId).stream()
        .map(this::response)
        .toList();
  }

  @Transactional
  public ScenarioSequenceResponse create(
      UUID projectId, ScenarioSequenceRequest request, User owner) {
    projectService.getOwnedProject(projectId, owner);
    if (sequences.countByProjectId(projectId) >= ScenarioSequence.MAX_PER_PROJECT) {
      throw new BusinessRuleException(
          "A project keeps at most " + ScenarioSequence.MAX_PER_PROJECT + " sequences");
    }
    check(projectId, request.steps());
    ScenarioSequence sequence = new ScenarioSequence(projectId);
    apply(sequence, request);
    return response(sequences.saveAndFlush(sequence));
  }

  @Transactional
  public ScenarioSequenceResponse update(
      UUID projectId, UUID id, ScenarioSequenceRequest request, User owner) {
    ScenarioSequence sequence = owned(projectId, id, owner);
    check(projectId, request.steps());
    apply(sequence, request);
    sequence.touch(clock.instant());
    ScenarioSequence saved = sequences.saveAndFlush(sequence);
    sync(projectId);
    return response(saved);
  }

  @Transactional
  public void delete(UUID projectId, UUID id, User owner) {
    ScenarioSequence sequence = owned(projectId, id, owner);
    boolean wasRunning = sequence.isRunning();
    sequences.delete(sequence);
    sequences.flush();
    if (wasRunning) {
      scenarioService.setActive(projectId, null);
    }
  }

  /** Starts a sequence from its first step; another running one stops. */
  @Transactional
  public ScenarioSequenceResponse start(UUID projectId, UUID id, User owner) {
    ScenarioSequence sequence = owned(projectId, id, owner);
    sequences
        .findFirstByProjectIdAndRunningTrue(projectId)
        .filter(running -> !running.getId().equals(id))
        .ifPresent(running -> {
          running.setRunning(false);
          running.setStartedAt(null);
          sequences.saveAndFlush(running);
        });
    sequence.setRunning(true);
    sequence.setStartedAt(clock.instant());
    ScenarioSequence saved = sequences.saveAndFlush(sequence);
    sync(projectId);
    return response(saved);
  }

  /** Stops whichever sequence runs; the project goes back to no scenario. */
  @Transactional
  public void stop(UUID projectId, User owner) {
    projectService.getOwnedProject(projectId, owner);
    sequences
        .findFirstByProjectIdAndRunningTrue(projectId)
        .ifPresent(running -> {
          running.setRunning(false);
          running.setStartedAt(null);
          sequences.saveAndFlush(running);
        });
    scenarioService.setActive(projectId, null);
  }

  /**
   * Brings the project's active scenario in line with its running sequence: the scenario of the
   * current step, or none for a step without one. A sequence that has ended stops and leaves none.
   */
  @Transactional
  public void sync(UUID projectId) {
    ScenarioSequence running = sequences.findFirstByProjectIdAndRunningTrue(projectId).orElse(null);
    if (running == null) {
      return;
    }
    List<ScenarioSequenceStep> steps = json.steps(running);
    ScenarioSequenceResponse.@Nullable Position position = positionOf(running, steps);
    if (position == null) {
      running.setRunning(false);
      running.setStartedAt(null);
      sequences.saveAndFlush(running);
      scenarioService.setActive(projectId, null);
      return;
    }
    UUID scenarioId = steps.get(position.step()).scenarioId();
    boolean exists =
        scenarioId != null && scenarios.findByIdAndProjectId(scenarioId, projectId).isPresent();
    scenarioService.setActive(projectId, exists ? scenarioId : null);
  }

  /** The projects that have a running sequence, for the runner. */
  @Transactional(readOnly = true)
  public List<UUID> runningProjects() {
    return sequences.findAllByRunningTrue().stream()
        .map(ScenarioSequence::getProjectId)
        .distinct()
        .toList();
  }

  /** Where a running sequence is now, or null once a sequence that does not loop has ended. */
  ScenarioSequenceResponse.@Nullable Position positionOf(
      ScenarioSequence sequence, List<ScenarioSequenceStep> steps) {
    Instant startedAt = sequence.getStartedAt();
    if (!sequence.isRunning() || startedAt == null) {
      return null;
    }
    long total = steps.stream().mapToLong(ScenarioSequenceStep::seconds).sum();
    if (total <= 0) {
      return null;
    }
    double elapsed = Math.max(0, Duration.between(startedAt, clock.instant()).toMillis() / 1000.0);
    if (!sequence.isLoop() && elapsed >= total) {
      return null;
    }
    int round = (int) Math.floor(elapsed / total);
    double left = elapsed % total;
    for (int index = 0; index < steps.size(); index++) {
      int seconds = steps.get(index).seconds();
      if (left < seconds) {
        return new ScenarioSequenceResponse.Position(
            index, (int) Math.ceil(seconds - left), round + 1);
      }
      left -= seconds;
    }
    return null;
  }

  private void check(UUID projectId, List<ScenarioSequenceStep> steps) {
    List<InvalidField> problems = new ArrayList<>();
    if (steps.isEmpty() || steps.size() > ScenarioSequence.MAX_STEPS) {
      problems.add(
          new InvalidField(
              "steps", "must have between 1 and " + ScenarioSequence.MAX_STEPS + " steps"));
    }
    Set<UUID> known = new HashSet<>();
    scenarios.findAllByProjectIdOrderByCreatedAtDesc(projectId).stream()
        .map(MockScenario::getId)
        .forEach(known::add);
    for (int i = 0; i < steps.size(); i++) {
      ScenarioSequenceStep step = steps.get(i);
      if (step.seconds() < ScenarioSequence.MIN_SECONDS
          || step.seconds() > ScenarioSequence.MAX_SECONDS) {
        problems.add(
            new InvalidField(
                "steps[" + i + "].seconds",
                "must be between "
                    + ScenarioSequence.MIN_SECONDS
                    + " and "
                    + ScenarioSequence.MAX_SECONDS));
      }
      if (step.scenarioId() != null && !known.contains(step.scenarioId())) {
        problems.add(new InvalidField("steps[" + i + "].scenarioId", "unknown scenario"));
      }
    }
    if (!problems.isEmpty()) {
      throw new InvalidFieldsException(problems);
    }
  }

  private void apply(ScenarioSequence sequence, ScenarioSequenceRequest request) {
    sequence.setName(request.name().strip());
    sequence.setStepsJson(json.write(request.steps()));
    sequence.setLoop(request.loop());
  }

  private ScenarioSequence owned(UUID projectId, UUID id, User owner) {
    projectService.getOwnedProject(projectId, owner);
    return sequences
        .findByIdAndProjectId(id, projectId)
        .orElseThrow(() -> ResourceNotFoundException.of("Sequence", id));
  }

  private ScenarioSequenceResponse response(ScenarioSequence sequence) {
    List<ScenarioSequenceStep> steps = json.steps(sequence);
    return new ScenarioSequenceResponse(
        sequence.getName(),
        steps,
        sequence.isLoop(),
        sequence.getId(),
        sequence.isRunning(),
        sequence.getStartedAt(),
        positionOf(sequence, steps),
        sequence.getCreatedAt());
  }
}
