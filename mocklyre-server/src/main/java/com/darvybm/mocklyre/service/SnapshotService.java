package com.darvybm.mocklyre.service;

import com.darvybm.mocklyre.dto.response.SnapshotCompareResponse;
import com.darvybm.mocklyre.dto.response.SnapshotFile;
import com.darvybm.mocklyre.dto.response.SnapshotResourceDiff;
import com.darvybm.mocklyre.dto.response.SnapshotResourceDiff.Status;
import com.darvybm.mocklyre.dto.response.SnapshotRestoreResponse;
import com.darvybm.mocklyre.dto.response.SnapshotSummaryResponse;
import com.darvybm.mocklyre.exception.BadRequestException;
import com.darvybm.mocklyre.exception.BusinessRuleException;
import com.darvybm.mocklyre.exception.ResourceNotFoundException;
import com.darvybm.mocklyre.model.entity.MockRecord;
import com.darvybm.mocklyre.model.entity.MockResource;
import com.darvybm.mocklyre.model.entity.Project;
import com.darvybm.mocklyre.model.entity.Snapshot;
import com.darvybm.mocklyre.model.entity.User;
import com.darvybm.mocklyre.model.enums.SnapshotAction;
import com.darvybm.mocklyre.model.enums.SnapshotKind;
import com.darvybm.mocklyre.repository.MockResourceRepository;
import com.darvybm.mocklyre.repository.ProjectRepository;
import com.darvybm.mocklyre.repository.SnapshotRepository;
import java.io.IOException;
import java.io.OutputStream;
import java.time.Clock;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.JsonGenerator;
import tools.jackson.databind.json.JsonMapper;

/**
 * Snapshots of a project's records: taken by hand, or on their own before an action that replaces
 * or deletes records (when the project keeps them on), to restore or compare them later.
 *
 * <p>A snapshot keeps each resource's records in one of two ways:
 *
 * <ul>
 *   <li>As rows of its own ({@code snapshot_records}): snapshots taken by hand and imported files.
 *       Taking one copies the rows inside the database, a single statement per resource.
 *   <li>By pointing to a dataset the resource no longer uses ({@code snapshot_resources.dataset}):
 *       automatic snapshots. An action that replaces a list writes the new records to a fresh
 *       dataset and leaves the old one as it was (see {@link ResourceData#replace}), so keeping it
 *       costs nothing: no row is copied or deleted while the user waits. A bulk delete moves the
 *       deleted rows to a dataset of their own, a "partial" snapshot that can put them back.
 * </ul>
 *
 * <p>Either way taking, restoring and comparing run in the database however many records there are;
 * only import and export go through them, a chunk at a time. Datasets a snapshot stops pointing to
 * (deleted, or pruned past the project's limit) go to the trash, which {@link DatasetSweeper}
 * empties in the background.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class SnapshotService {

  /** Most snapshots a project keeps, counting both kinds. */
  static final int MAX_SNAPSHOTS = 30;

  static final int NAME_MAX = 80;

  /**
   * One resource of a snapshot: where it is in it, what it was and how many records it kept, and
   * where those are: its own rows when {@code dataset} is null, else that dataset of the resource.
   */
  record SavedResource(
      UUID snapshotId,
      int position,
      String name,
      String basePath,
      String idField,
      int count,
      @Nullable UUID resourceId,
      @Nullable UUID dataset,
      boolean partial) {

    /** Whether it points to a dataset of this resource, as it is now. */
    boolean pointsTo(MockResource resource) {
      return dataset != null && resource.getId().equals(resourceId);
    }
  }

  private static final String INSERT_RECORD =
      "INSERT INTO snapshot_records (snapshot_id, resource_position, position, record_key, data)"
          + " VALUES (?, ?, ?, ?, ?)";

  private final SnapshotRepository snapshots;
  private final MockResourceRepository resources;
  private final ProjectRepository projects;
  private final ResourceData data;
  private final RecordLocks locks;
  private final ProjectService projectService;
  private final NamedParameterJdbcTemplate jdbc;
  private final JsonMapper jsonMapper;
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
    Snapshot snapshot = start(projectId, name.strip(), SnapshotKind.MANUAL, null, null);
    copyCurrent(projectId, snapshot);
    return summary(finish(snapshot));
  }

  @Transactional
  public SnapshotSummaryResponse importFile(UUID projectId, Map<String, Object> file, User owner) {
    projectService.getOwnedProject(projectId, owner);
    if (!SnapshotFile.FORMAT.equals(file.get("format"))
        || !(file.get("resources") instanceof List<?> list)) {
      throw new BadRequestException("The file is not a snapshot");
    }
    for (Object item : list) {
      if (!(item instanceof Map<?, ?> resource)
          || !(resource.get("basePath") instanceof String)
          || !(resource.get("records") instanceof List<?> records)
          || !records.stream().allMatch(Map.class::isInstance)) {
        throw new BadRequestException("The file is not a snapshot");
      }
    }
    checkRoom(projectId);
    String name =
        file.get("name") instanceof String text && !text.isBlank() ? text.strip() : "Importado";
    Snapshot snapshot = start(projectId, cut(name, NAME_MAX), SnapshotKind.MANUAL, null, null);
    int position = 0;
    for (Object item : list) {
      Map<?, ?> resource = (Map<?, ?>) item;
      String basePath = (String) resource.get("basePath");
      String idField =
          resources
              .findByProjectIdAndBasePath(projectId, basePath)
              .map(MockResource::getIdField)
              .orElse("id");
      String resourceName = resource.get("name") instanceof String text ? text : basePath;
      position++;
      addResource(snapshot, position, resourceName, basePath, idField);
      @SuppressWarnings("unchecked")
      List<Map<String, Object>> typed = (List<Map<String, Object>>) resource.get("records");
      addRecords(snapshot, position, idField, typed);
    }
    return summary(finish(snapshot));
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
    discard(owned(projectId, id, owner));
  }

  /** Deletes a snapshot, handing the datasets it pointed to to the trash. */
  private void discard(Snapshot snapshot) {
    jdbc.update(
        "INSERT INTO dataset_trash (dataset, resource_id)"
            + " SELECT dataset, resource_id FROM snapshot_resources"
            + " WHERE snapshot_id = :snapshot AND dataset IS NOT NULL AND resource_id IS NOT NULL",
        new MapSqlParameterSource("snapshot", snapshot.getId()));
    snapshots.delete(snapshot);
  }

  /**
   * Puts the snapshot's records back in the resources that still exist. The lists it replaces are
   * kept by an automatic snapshot, at no cost (see {@link Backup}).
   *
   * <p>Each resource takes the fastest way its records allow: a dataset of the same resource with
   * the same id field is copied in one statement inside the database; rows of the snapshot's own,
   * or a resource whose id field changed since, go through {@link ResourceData#replace} so each
   * record gets its key anew. A partial snapshot (a bulk delete) only puts back what it took out.
   * The snapshot keeps its records either way, so it can be restored again.
   */
  @Transactional
  public SnapshotRestoreResponse restore(UUID projectId, UUID id, User owner) {
    Snapshot snapshot = owned(projectId, id, owner);
    Backup backup = backup(projectId, SnapshotAction.RESTORE, snapshot.getName());
    int restored = 0;
    for (SavedResource saved : saved(snapshot.getId())) {
      if (saved.partial()) {
        // Putting records back adds them to the list as it is; a whole list takes its place.
        resources.findIdByPath(projectId, saved.basePath()).ifPresent(locks::all);
      }
      Optional<MockResource> target =
          resources.findByProjectIdAndBasePath(projectId, saved.basePath());
      if (target.isEmpty()) {
        continue;
      }
      MockResource current = target.get();
      if (saved.partial()) {
        restored += saved.pointsTo(current) ? data.putBack(current, saved.dataset()) : 0;
      } else {
        ResourceData.Replaced replaced =
            saved.pointsTo(current) && saved.idField().equals(current.getIdField())
                ? data.copyInDatabase(
                    current, Objects.requireNonNull(saved.dataset()), MockRecord.REAL, null)
                : copy(saved, current, MockRecord.REAL);
        backup.keep(current, Objects.requireNonNull(replaced.released()), false);
        restored += replaced.count();
      }
      current.touch(clock.instant());
      resources.save(current);
    }
    Optional<Snapshot> kept = backup.finish();
    return new SnapshotRestoreResponse(restored, kept.map(SnapshotService::summary).orElse(null));
  }

  /** How the records changed since the snapshot, resource by resource. */
  public SnapshotCompareResponse compare(UUID projectId, UUID id, User owner) {
    Snapshot snapshot = owned(projectId, id, owner);
    List<SavedResource> saved = saved(snapshot.getId());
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
                before.count(),
                0));
        continue;
      }
      // Records by key on both sides: only in the current ones, only in the snapshot, or in both
      // with other values.
      // A partial snapshot holds only what a bulk delete took out, so only those records are
      // compared: the current ones it never had are not "added".
      MapSqlParameterSource params =
          new MapSqlParameterSource()
              .addValue("resource", resource.getId())
              .addValue("live", resource.getLiveDataset());
      Map<String, Object> counts =
          jdbc.queryForMap(
              "SELECT count(*) FILTER (WHERE s.record_key IS NULL) AS added,"
                  + " count(*) FILTER (WHERE c.record_key IS NULL) AS removed,"
                  + " count(*) FILTER (WHERE s.record_key IS NOT NULL AND c.record_key IS NOT NULL"
                  + " AND s.data::jsonb IS DISTINCT FROM c.data::jsonb) AS changed,"
                  + " count(c.record_key) AS current"
                  + " FROM ("
                  + source(before, params)
                  + ") s"
                  + (before.partial() ? " LEFT JOIN" : " FULL JOIN")
                  + " (SELECT record_key, data FROM resource_records"
                  + " WHERE resource_id = :resource AND dataset = :live) c"
                  + " ON s.record_key = c.record_key",
              params);
      int added = number(counts.get("added"));
      int removed = number(counts.get("removed"));
      int changed = number(counts.get("changed"));
      diffs.add(
          new SnapshotResourceDiff(
              resource.getId(),
              resource.getName(),
              resource.getBasePath(),
              added + removed + changed == 0 ? Status.SAME : Status.CHANGED,
              added,
              removed,
              changed,
              before.count(),
              number(counts.get("current"))));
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

  /**
   * Writes the snapshot as a file that import takes, its records a chunk at a time as they are
   * stored, so a large snapshot is never held at once.
   */
  public void export(UUID projectId, UUID id, User owner, OutputStream out) throws IOException {
    Snapshot snapshot = owned(projectId, id, owner);
    List<SavedResource> saved = saved(snapshot.getId());
    try (JsonGenerator json = jsonMapper.createGenerator(out)) {
      json.writeStartObject();
      json.writeStringProperty("format", SnapshotFile.FORMAT);
      json.writeNumberProperty("version", SnapshotFile.VERSION);
      json.writeStringProperty("name", snapshot.getName());
      json.writeName("createdAt");
      json.writeRawValue(jsonMapper.writeValueAsString(snapshot.getCreatedAt()));
      json.writeArrayPropertyStart("resources");
      for (SavedResource resource : saved) {
        json.writeStartObject();
        json.writeStringProperty("name", resource.name());
        json.writeStringProperty("basePath", resource.basePath());
        json.writeArrayPropertyStart("records");
        forEachText(resource, texts -> texts.forEach(json::writeRawValue));
        json.writeEndArray();
        json.writeEndObject();
      }
      json.writeEndArray();
      json.writeEndObject();
    }
  }

  /**
   * Where the records an action replaces or takes out go: an automatic snapshot when the project
   * keeps them, else the trash. Created before the action and finished after it; the snapshot is
   * only made if the action released something.
   */
  public Backup backup(UUID projectId, SnapshotAction action, String target) {
    Project project = projects.findById(projectId).orElse(null);
    boolean keep = project != null && project.getSettings().isAutoSnapshots();
    int limit = project == null ? 0 : project.getSettings().getAutoSnapshotsKeep();
    return new Backup(projectId, action, target, keep, limit);
  }

  /**
   * Collects the datasets an action leaves, as the resources of one automatic snapshot. Nothing is
   * copied: the snapshot points to them (see the class comment).
   */
  public final class Backup {

    private final UUID projectId;
    private final SnapshotAction action;
    private final String target;
    private final boolean keep;
    private final int limit;
    private @Nullable Snapshot snapshot;
    private int position;

    private Backup(UUID projectId, SnapshotAction action, String target, boolean keep, int limit) {
      this.projectId = projectId;
      this.action = action;
      this.target = target;
      this.keep = keep;
      this.limit = limit;
    }

    /** Whether the project keeps automatic snapshots, so what is kept can be undone. */
    public boolean keeps() {
      return keep;
    }

    /**
     * Keeps a dataset the resource no longer uses: the whole list it had, or, when partial, only
     * the records an action took out of it.
     */
    public void keep(MockResource resource, UUID dataset, boolean partial) {
      if (!keep) {
        data.trash(resource, dataset);
        return;
      }
      if (snapshot == null) {
        snapshot = start(projectId, cut(target, NAME_MAX), SnapshotKind.AUTO, action, target);
      }
      position++;
      jdbc.update(
          "INSERT INTO snapshot_resources"
              + " (snapshot_id, position, name, base_path, id_field, resource_id, dataset, partial)"
              + " VALUES (:snapshot, :position, :name, :basePath, :idField, :resource, :dataset,"
              + " :partial)",
          new MapSqlParameterSource()
              .addValue("snapshot", snapshot.getId())
              .addValue("position", position)
              .addValue("name", cut(resource.getName(), 255))
              .addValue("basePath", cut(resource.getBasePath(), 255))
              .addValue("idField", cut(resource.getIdField(), 255))
              .addValue("resource", resource.getId())
              .addValue("dataset", dataset)
              .addValue("partial", partial));
    }

    /**
     * Counts the snapshot and drops the oldest automatic ones past the project's limit.
     *
     * @return the snapshot, or empty when nothing was kept
     */
    public Optional<Snapshot> finish() {
      if (snapshot == null) {
        return Optional.empty();
      }
      Snapshot done = SnapshotService.this.finish(snapshot);
      snapshots.findAllByProjectIdAndKindOrderByCreatedAtDesc(projectId, SnapshotKind.AUTO).stream()
          .filter(old -> !old.getId().equals(done.getId()))
          .skip(Math.max(0, limit - 1L))
          .forEach(SnapshotService.this::discard);
      return Optional.of(done);
    }
  }

  /** A snapshot of the project, for a scenario that serves its records. */
  public Snapshot snapshotOf(UUID projectId, UUID id) {
    return snapshots
        .findByIdAndProjectId(id, projectId)
        .orElseThrow(() -> ResourceNotFoundException.of("Snapshot", id));
  }

  /**
   * Puts the records the snapshot kept for a resource's base path in a dataset of it, in place of
   * the ones there; none when the snapshot has no resource at that path.
   *
   * @return how many records the dataset keeps now
   */
  @Transactional
  public int copyInto(Snapshot snapshot, MockResource resource, UUID dataset) {
    return saved(snapshot.getId()).stream()
        .filter(saved -> saved.basePath().equals(resource.getBasePath()))
        .findFirst()
        .map(saved ->
            saved.pointsTo(resource)
                ? data.copyInDatabase(
                        resource, Objects.requireNonNull(saved.dataset()), dataset, null)
                    .count()
                : copy(saved, resource, dataset).count())
        .orElseGet(() -> data.replaceAll(resource, dataset, List.of()));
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

  // ---------------------------------------------------------------- storing

  private Snapshot start(
      UUID projectId,
      String name,
      SnapshotKind kind,
      @Nullable SnapshotAction action,
      @Nullable String target) {
    Snapshot snapshot = new Snapshot(projectId, name, kind);
    snapshot.setAction(action);
    snapshot.setActionTarget(target == null ? null : cut(target, 100));
    return snapshots.saveAndFlush(snapshot);
  }

  /** Counts what the snapshot keeps, once its records are in. */
  private Snapshot finish(Snapshot snapshot) {
    // Its own rows plus the rows of the datasets it points to.
    Map<String, Object> totals =
        jdbc.queryForMap(
            "SELECT (SELECT count(*) FROM snapshot_resources WHERE snapshot_id = :snapshot)"
                + " AS resources, count(*) AS records,"
                + " coalesce(sum(octet_length(data)), 0) AS size FROM ("
                + " SELECT data FROM snapshot_records WHERE snapshot_id = :snapshot"
                + " UNION ALL SELECT r.data FROM snapshot_resources p JOIN resource_records r"
                + " ON r.resource_id = p.resource_id AND r.dataset = p.dataset"
                + " WHERE p.snapshot_id = :snapshot) a",
            new MapSqlParameterSource("snapshot", snapshot.getId()));
    snapshot.setResourceCount(number(totals.get("resources")));
    snapshot.setRecordCount(number(totals.get("records")));
    snapshot.setSizeBytes(((Number) totals.get("size")).longValue());
    return snapshots.saveAndFlush(snapshot);
  }

  /** Copies the real records of every resource of the project into the snapshot. */
  private void copyCurrent(UUID projectId, Snapshot snapshot) {
    int position = 0;
    for (MockResource resource : resources.findAllByProjectIdOrderByBasePathAsc(projectId)) {
      position++;
      addResource(
          snapshot, position, resource.getName(), resource.getBasePath(), resource.getIdField());
      jdbc.update(
          "INSERT INTO snapshot_records"
              + " (snapshot_id, resource_position, position, record_key, data)"
              + " SELECT :snapshot, :position, row_number() OVER (ORDER BY r.position),"
              + " r.record_key, r.data FROM resource_records r"
              + " WHERE r.resource_id = :resource AND r.dataset = :live",
          new MapSqlParameterSource()
              .addValue("snapshot", snapshot.getId())
              .addValue("position", position)
              .addValue("resource", resource.getId())
              .addValue("live", resource.getLiveDataset()));
    }
  }

  private void addResource(
      Snapshot snapshot, int position, String name, String basePath, String idField) {
    jdbc.update(
        "INSERT INTO snapshot_resources (snapshot_id, position, name, base_path, id_field)"
            + " VALUES (:snapshot, :position, :name, :basePath, :idField)",
        new MapSqlParameterSource()
            .addValue("snapshot", snapshot.getId())
            .addValue("position", position)
            .addValue("name", cut(name, 255))
            .addValue("basePath", cut(basePath, 255))
            .addValue("idField", cut(idField, 255)));
  }

  /**
   * Adds records from a file, a chunk at a time; each needs an id, none repeated, and no more than
   * a resource keeps.
   */
  private void addRecords(
      Snapshot snapshot, int resourcePosition, String idField, List<Map<String, Object>> list) {
    if (list.size() > data.maxRecords()) {
      throw ResourceData.tooMany(data.maxRecords());
    }
    Set<String> keys = new HashSet<>();
    List<Object[]> rows = new ArrayList<>(Math.min(list.size(), ResourceData.CHUNK));
    long position = 0;
    for (Map<String, Object> record : list) {
      String key = ResourceData.keyOf(record.get(idField));
      if (key.isEmpty() || key.length() > 255) {
        throw new BusinessRuleException(
            "Every record needs " + idField + ", of at most 255 characters");
      }
      if (!keys.add(key)) {
        throw new BusinessRuleException(
            idField + " must not repeat: " + key + " is in two records");
      }
      rows.add(
          new Object[] {snapshot.getId(), resourcePosition, ++position, key, data.write(record)});
      if (rows.size() >= ResourceData.CHUNK) {
        insert(rows);
      }
    }
    insert(rows);
  }

  private void insert(List<Object[]> rows) {
    if (rows.isEmpty()) {
      return;
    }
    jdbc.getJdbcTemplate().batchUpdate(INSERT_RECORD, rows);
    rows.clear();
  }

  // ---------------------------------------------------------------- reading

  private List<SavedResource> saved(UUID snapshotId) {
    return jdbc.query(
        "SELECT p.position, p.name, p.base_path, p.id_field,"
            + " CASE WHEN p.dataset IS NULL THEN"
            + " (SELECT count(*) FROM snapshot_records r WHERE r.snapshot_id = p.snapshot_id"
            + " AND r.resource_position = p.position)"
            + " ELSE (SELECT count(*) FROM resource_records r"
            + " WHERE r.resource_id = p.resource_id AND r.dataset = p.dataset) END AS records,"
            + " p.resource_id, p.dataset, p.partial"
            + " FROM snapshot_resources p WHERE p.snapshot_id = :snapshot ORDER BY p.position",
        new MapSqlParameterSource("snapshot", snapshotId),
        (row, index) ->
            new SavedResource(
                snapshotId,
                row.getInt(1),
                row.getString(2),
                row.getString(3),
                row.getString(4),
                row.getInt(5),
                row.getObject(6, UUID.class),
                row.getObject(7, UUID.class),
                row.getBoolean(8)));
  }

  /**
   * The query of a saved resource's records (position, record_key, data), wherever they are, with
   * its parameters added. Wrapped by the callers, Postgres still reaches them through the index.
   */
  private static String source(SavedResource saved, MapSqlParameterSource params) {
    if (saved.dataset() == null) {
      params.addValue("sSnapshot", saved.snapshotId()).addValue("sPosition", saved.position());
      return "SELECT position, record_key, data FROM snapshot_records"
          + " WHERE snapshot_id = :sSnapshot AND resource_position = :sPosition";
    }
    params.addValue("sResource", saved.resourceId()).addValue("sDataset", saved.dataset());
    return "SELECT position, record_key, data FROM resource_records"
        + " WHERE resource_id = :sResource AND dataset = :sDataset";
  }

  /**
   * Puts a saved resource's records in a dataset, in place of the ones there, a chunk at a time;
   * each gets its key from the resource's id field as it is now.
   */
  private ResourceData.Replaced copy(SavedResource saved, MockResource resource, UUID dataset) {
    if (saved.count() > data.maxRecords()) {
      throw ResourceData.tooMany(data.maxRecords());
    }
    return data.replace(resource, dataset, records(saved));
  }

  /** A saved resource's records, in order, read a chunk at a time as they are needed. */
  private Iterator<Map<String, Object>> records(SavedResource saved) {
    return new Iterator<>() {
      private final Deque<String> buffer = new ArrayDeque<>();
      private long after = Long.MIN_VALUE;
      private boolean done;

      @Override
      public boolean hasNext() {
        if (buffer.isEmpty() && !done) {
          long[] last = {after};
          int read =
              chunk(
                  saved,
                  after,
                  (position, text) -> {
                    last[0] = position;
                    buffer.add(text);
                  });
          done = read < ResourceData.CHUNK;
          after = last[0];
        }
        return !buffer.isEmpty();
      }

      @Override
      public Map<String, Object> next() {
        if (!hasNext()) {
          throw new NoSuchElementException();
        }
        return data.read(buffer.removeFirst());
      }
    };
  }

  /** Every record of a saved resource, in order, a chunk at a time as stored JSON. */
  private void forEachText(SavedResource saved, Consumer<List<String>> chunk) {
    long after = Long.MIN_VALUE;
    while (true) {
      List<String> texts = new ArrayList<>(ResourceData.CHUNK);
      long[] last = {after};
      int read =
          chunk(
              saved,
              after,
              (position, text) -> {
                last[0] = position;
                texts.add(text);
              });
      if (read > 0) {
        chunk.accept(texts);
      }
      if (read < ResourceData.CHUNK) {
        return;
      }
      after = last[0];
    }
  }

  /**
   * Reads the next chunk of a saved resource's records after a position, keyset style: each chunk
   * starts where the last ended, through the index, however far into the list.
   *
   * @return how many it read
   */
  private int chunk(SavedResource saved, long after, RowReader row) {
    MapSqlParameterSource params =
        new MapSqlParameterSource().addValue("after", after).addValue("chunk", ResourceData.CHUNK);
    int[] read = {0};
    jdbc.query(
        "SELECT s.position, s.data FROM ("
            + source(saved, params)
            + ") s WHERE s.position > :after ORDER BY s.position LIMIT :chunk",
        params,
        result -> {
          read[0]++;
          row.accept(result.getLong(1), result.getString(2));
        });
    return read[0];
  }

  /** A position and a record's stored JSON. */
  @FunctionalInterface
  private interface RowReader {
    void accept(long position, String text);
  }

  private static int number(@Nullable Object value) {
    return value == null ? 0 : ((Number) value).intValue();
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
