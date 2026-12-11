package com.darvybm.mockupapi.service;

import com.darvybm.mockupapi.dto.response.SnapshotCompareResponse;
import com.darvybm.mockupapi.dto.response.SnapshotFile;
import com.darvybm.mockupapi.dto.response.SnapshotFile.SnapshotFileResource;
import com.darvybm.mockupapi.dto.response.SnapshotResourceDiff;
import com.darvybm.mockupapi.dto.response.SnapshotResourceDiff.Status;
import com.darvybm.mockupapi.dto.response.SnapshotRestoreResponse;
import com.darvybm.mockupapi.dto.response.SnapshotSummaryResponse;
import com.darvybm.mockupapi.exception.BadRequestException;
import com.darvybm.mockupapi.exception.BusinessRuleException;
import com.darvybm.mockupapi.exception.ResourceNotFoundException;
import com.darvybm.mockupapi.model.entity.MockResource;
import com.darvybm.mockupapi.model.entity.Project;
import com.darvybm.mockupapi.model.entity.Snapshot;
import com.darvybm.mockupapi.model.entity.SnapshotData;
import com.darvybm.mockupapi.model.entity.User;
import com.darvybm.mockupapi.model.enums.SnapshotAction;
import com.darvybm.mockupapi.model.enums.SnapshotKind;
import com.darvybm.mockupapi.repository.MockResourceRepository;
import com.darvybm.mockupapi.repository.ProjectRepository;
import com.darvybm.mockupapi.repository.SnapshotDataRepository;
import com.darvybm.mockupapi.repository.SnapshotRepository;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;

/**
 * Snapshots of a project's records: taken by hand, or on their own before an action that replaces
 * or deletes records (when the project keeps them on), to restore or compare them later.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class SnapshotService {

  /** Most snapshots a project keeps, counting both kinds. */
  static final int MAX_SNAPSHOTS = 30;

  static final int NAME_MAX = 80;

  /** The records of one resource in a snapshot. */
  record SavedResource(
      String name, String basePath, String idField, List<Map<String, Object>> records) {}

  private static final TypeReference<List<SavedResource>> SAVED = new TypeReference<>() {};

  private final SnapshotRepository snapshots;
  private final SnapshotDataRepository snapshotData;
  private final MockResourceRepository resources;
  private final ProjectRepository projects;
  private final ResourceData data;
  private final ProjectService projectService;
  private final Clock clock;

  public List<SnapshotSummaryResponse> list(UUID projectId, User owner) {
    projectService.getOwnedProject(projectId, owner);
    return snapshots.findAllByProjectIdOrderByCreatedAtDesc(projectId).stream()
        .map(SnapshotService::summary)
        .toList();
  }

  @Transactional
  public SnapshotSummaryResponse create(UUID projectId, String name, User owner) {
    projectService.getOwnedProject(projectId, owner);
    checkRoom(projectId);
    return summary(
        store(projectId, name.strip(), current(projectId), SnapshotKind.MANUAL, null, null));
  }

  @Transactional
  public SnapshotSummaryResponse importFile(UUID projectId, Map<String, Object> file, User owner) {
    projectService.getOwnedProject(projectId, owner);
    if (!SnapshotFile.FORMAT.equals(file.get("format"))
        || !(file.get("resources") instanceof List<?> list)) {
      throw new BadRequestException("The file is not a snapshot");
    }
    checkRoom(projectId);
    List<SavedResource> saved = new ArrayList<>();
    for (Object item : list) {
      if (!(item instanceof Map<?, ?> resource)
          || !(resource.get("basePath") instanceof String basePath)
          || !(resource.get("records") instanceof List<?> records)
          || !records.stream().allMatch(Map.class::isInstance)) {
        throw new BadRequestException("The file is not a snapshot");
      }
      String idField =
          resources
              .findByProjectIdAndBasePath(projectId, basePath)
              .map(MockResource::getIdField)
              .orElse("id");
      String name = resource.get("name") instanceof String text ? text : basePath;
      @SuppressWarnings("unchecked")
      List<Map<String, Object>> typed = (List<Map<String, Object>>) records;
      saved.add(new SavedResource(name, basePath, idField, typed));
    }
    String name =
        file.get("name") instanceof String text && !text.isBlank() ? text.strip() : "Importado";
    return summary(store(projectId, cut(name, NAME_MAX), saved, SnapshotKind.MANUAL, null, null));
  }

  /** Renames a snapshot. Named by hand, it is no longer a backup that can be dropped. */
  @Transactional
  public SnapshotSummaryResponse rename(UUID projectId, UUID id, String name, User owner) {
    Snapshot snapshot = owned(projectId, id, owner);
    snapshot.setName(name.strip());
    snapshot.setKind(SnapshotKind.MANUAL);
    snapshot.setAction(null);
    snapshot.setActionTarget(null);
    return summary(snapshots.saveAndFlush(snapshot));
  }

  @Transactional
  public void delete(UUID projectId, UUID id, User owner) {
    snapshots.delete(owned(projectId, id, owner));
  }

  /** Puts the snapshot's records back in the resources that still exist. */
  @Transactional
  public SnapshotRestoreResponse restore(UUID projectId, UUID id, User owner) {
    Snapshot snapshot = owned(projectId, id, owner);
    List<SavedResource> saved = load(snapshot);
    Optional<Snapshot> backup = autoSnapshot(projectId, SnapshotAction.RESTORE, snapshot.getName());
    int restored = 0;
    for (SavedResource resource : saved) {
      Optional<MockResource> target =
          resources.findByProjectIdAndBasePath(projectId, resource.basePath());
      if (target.isEmpty()) {
        continue;
      }
      MockResource current = target.get();
      data.replaceAll(current, ResourceService.checkedList(current, resource.records()));
      current.touch(clock.instant());
      resources.save(current);
      restored += resource.records().size();
    }
    return new SnapshotRestoreResponse(restored, backup.map(SnapshotService::summary).orElse(null));
  }

  /** How the records changed since the snapshot, resource by resource. */
  public SnapshotCompareResponse compare(UUID projectId, UUID id, User owner) {
    Snapshot snapshot = owned(projectId, id, owner);
    List<SavedResource> saved = load(snapshot);
    List<MockResource> now = resources.findAllByProjectIdOrderByBasePathAsc(projectId);
    List<SnapshotResourceDiff> diffs = new ArrayList<>();
    for (SavedResource before : saved) {
      MockResource resource =
          now.stream()
              .filter(candidate -> candidate.getBasePath().equals(before.basePath()))
              .findFirst()
              .orElse(null);
      if (resource == null) {
        diffs.add(
            new SnapshotResourceDiff(
                null,
                before.name(),
                before.basePath(),
                Status.ONLY_IN_SNAPSHOT,
                0,
                0,
                0,
                before.records().size(),
                0));
        continue;
      }
      Map<String, String> old = keyed(before.records(), before.idField());
      Map<String, String> current = keyed(data.records(resource), resource.getIdField());
      int added = 0;
      int changed = 0;
      for (Map.Entry<String, String> entry : current.entrySet()) {
        String was = old.get(entry.getKey());
        if (was == null) {
          added++;
        } else if (!was.equals(entry.getValue())) {
          changed++;
        }
      }
      int removed = (int) old.keySet().stream().filter(key -> !current.containsKey(key)).count();
      diffs.add(
          new SnapshotResourceDiff(
              resource.getId(),
              resource.getName(),
              resource.getBasePath(),
              added + removed + changed == 0 ? Status.SAME : Status.CHANGED,
              added,
              removed,
              changed,
              before.records().size(),
              current.size()));
    }
    for (MockResource resource : now) {
      if (saved.stream().anyMatch(before -> before.basePath().equals(resource.getBasePath()))) {
        continue;
      }
      int count = data.count(resource);
      diffs.add(
          new SnapshotResourceDiff(
              resource.getId(),
              resource.getName(),
              resource.getBasePath(),
              Status.ONLY_NOW,
              count,
              0,
              0,
              0,
              count));
    }
    return new SnapshotCompareResponse(diffs);
  }

  public SnapshotFile export(UUID projectId, UUID id, User owner) {
    Snapshot snapshot = owned(projectId, id, owner);
    return new SnapshotFile(
        SnapshotFile.FORMAT,
        SnapshotFile.VERSION,
        snapshot.getName(),
        snapshot.getCreatedAt(),
        load(snapshot).stream()
            .map(saved -> new SnapshotFileResource(saved.name(), saved.basePath(), saved.records()))
            .toList());
  }

  /**
   * Takes a snapshot before an action that replaces or deletes records, so it can be undone, unless
   * the project turned them off. Older automatic ones beyond the project's limit go.
   *
   * @return the snapshot, or empty when the project keeps no automatic snapshots
   */
  @Transactional
  public Optional<Snapshot> autoSnapshot(UUID projectId, SnapshotAction action, String target) {
    Project project = projects.findById(projectId).orElse(null);
    if (project == null || !project.getSettings().isAutoSnapshots()) {
      return Optional.empty();
    }
    Snapshot snapshot =
        store(
            projectId,
            cut(target, NAME_MAX),
            current(projectId),
            SnapshotKind.AUTO,
            action,
            target);
    List<Snapshot> autos =
        snapshots.findAllByProjectIdAndKindOrderByCreatedAtDesc(projectId, SnapshotKind.AUTO);
    int keep = project.getSettings().getAutoSnapshotsKeep();
    autos.stream()
        .filter(old -> !old.getId().equals(snapshot.getId()))
        .skip(Math.max(0, keep - 1L))
        .forEach(snapshots::delete);
    return Optional.of(snapshot);
  }

  /** A snapshot's name and its records by base path, for a scenario that serves them. */
  public Map.Entry<Snapshot, Map<String, List<Map<String, Object>>>> recordsOf(
      UUID projectId, UUID id) {
    Snapshot snapshot =
        snapshots
            .findByIdAndProjectId(id, projectId)
            .orElseThrow(() -> ResourceNotFoundException.of("Snapshot", id));
    Map<String, List<Map<String, Object>>> byPath = new LinkedHashMap<>();
    for (SavedResource resource : load(snapshot)) {
      byPath.put(resource.basePath(), resource.records());
    }
    return Map.entry(snapshot, byPath);
  }

  private Snapshot owned(UUID projectId, UUID id, User owner) {
    projectService.getOwnedProject(projectId, owner);
    return snapshots
        .findByIdAndProjectId(id, projectId)
        .orElseThrow(() -> ResourceNotFoundException.of("Snapshot", id));
  }

  private void checkRoom(UUID projectId) {
    if (snapshots.countByProjectId(projectId) >= MAX_SNAPSHOTS) {
      throw new BusinessRuleException("A project keeps at most " + MAX_SNAPSHOTS + " snapshots");
    }
  }

  /** The records of every resource of the project, as they are now. */
  private List<SavedResource> current(UUID projectId) {
    return resources.findAllByProjectIdOrderByBasePathAsc(projectId).stream()
        .map(resource ->
            new SavedResource(
                resource.getName(),
                resource.getBasePath(),
                resource.getIdField(),
                data.records(resource)))
        .toList();
  }

  private Snapshot store(
      UUID projectId,
      String name,
      List<SavedResource> saved,
      SnapshotKind kind,
      @Nullable SnapshotAction action,
      @Nullable String target) {
    String json = data.write(saved);
    Snapshot snapshot = new Snapshot(projectId, name, kind);
    snapshot.setAction(action);
    snapshot.setActionTarget(target == null ? null : cut(target, 100));
    snapshot.setResourceCount(saved.size());
    snapshot.setRecordCount(saved.stream().mapToInt(resource -> resource.records().size()).sum());
    snapshot.setSizeBytes(json.getBytes(StandardCharsets.UTF_8).length);
    Snapshot stored = snapshots.saveAndFlush(snapshot);
    snapshotData.save(new SnapshotData(stored.getId(), json));
    return stored;
  }

  private List<SavedResource> load(Snapshot snapshot) {
    return snapshotData
        .findById(snapshot.getId())
        .map(found -> data.parse(found.getData(), SAVED))
        .orElseThrow(() ->
            new BusinessRuleException("The records of this snapshot are no longer available"));
  }

  /** Each record as JSON, by its key. */
  private Map<String, String> keyed(List<Map<String, Object>> records, String idField) {
    Map<String, String> keyed = new LinkedHashMap<>();
    for (Map<String, Object> record : records) {
      keyed.put(ResourceData.keyOf(record.get(idField)), data.write(record));
    }
    return keyed;
  }

  private static String cut(String text, int max) {
    return text.length() <= max ? text : text.substring(0, max);
  }

  static SnapshotSummaryResponse summary(Snapshot snapshot) {
    return new SnapshotSummaryResponse(
        snapshot.getId(),
        snapshot.getName(),
        snapshot.getKind(),
        snapshot.getAction(),
        snapshot.getActionTarget(),
        Objects.requireNonNull(snapshot.getCreatedAt()),
        snapshot.getResourceCount(),
        snapshot.getRecordCount(),
        snapshot.getSizeBytes());
  }
}
