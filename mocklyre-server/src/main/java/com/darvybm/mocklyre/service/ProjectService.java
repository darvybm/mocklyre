package com.darvybm.mocklyre.service;

import com.darvybm.mocklyre.dto.request.AuthSettingsRequest;
import com.darvybm.mocklyre.dto.request.ProjectRequest;
import com.darvybm.mocklyre.dto.request.ProjectSettingsRequest;
import com.darvybm.mocklyre.dto.response.PageResponse;
import com.darvybm.mocklyre.dto.response.ProjectResponse;
import com.darvybm.mocklyre.dto.response.ProjectSummaryResponse;
import com.darvybm.mocklyre.exception.ConflictException;
import com.darvybm.mocklyre.exception.ResourceNotFoundException;
import com.darvybm.mocklyre.mapper.ProjectMapper;
import com.darvybm.mocklyre.model.entity.Project;
import com.darvybm.mocklyre.model.entity.User;
import com.darvybm.mocklyre.repository.ProjectRepository;
import com.darvybm.mocklyre.repository.UserRepository;
import com.darvybm.mocklyre.stream.StreamsChangedEvent;
import com.darvybm.mocklyre.validation.EntityValidator;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Project management. Every operation is scoped to the owner: projects of other users behave as if
 * they did not exist (404), so their existence is never revealed.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ProjectService {

  static final int MAX_PUBLIC_ID_ATTEMPTS = 5;

  private final ProjectRepository projectRepository;
  private final UserRepository userRepository;
  private final ProjectMapper projectMapper;
  private final EntityValidator entityValidator;
  private final ApplicationEventPublisher events;

  public PageResponse<ProjectSummaryResponse> list(User owner, Pageable pageable) {
    return PageResponse.of(
        projectRepository.findAllByOwnerId(owner.getId(), pageable), projectMapper::toSummary);
  }

  public ProjectResponse get(UUID id, User owner) {
    return projectMapper.toResponse(getOwnedProject(id, owner));
  }

  @Transactional
  public ProjectResponse create(ProjectRequest request, User owner) {
    String name = request.name().strip();
    userRepository.holdProjectNames(owner.getId());
    if (projectRepository.existsByOwnerIdAndNameIgnoreCase(owner.getId(), name)) {
      throw duplicateName(name);
    }
    return create(name, request, owner);
  }

  /** The same under a name the owner has not used yet: "Pokédex" gives "Pokédex (2)". */
  @Transactional
  public ProjectResponse createWithFreeName(ProjectRequest request, User owner) {
    String name = request.name().strip();
    userRepository.holdProjectNames(owner.getId());
    Set<String> taken =
        projectRepository.findAllByOwnerId(owner.getId()).stream()
            .map(project -> project.getName().toLowerCase(Locale.ROOT))
            .collect(Collectors.toSet());
    String free = name;
    for (int n = 2; taken.contains(free.toLowerCase(Locale.ROOT)); n++) {
      free = name + " (" + n + ")";
    }
    return create(free, request, owner);
  }

  private ProjectResponse create(String name, ProjectRequest request, User owner) {
    Project project = new Project(owner, name, request.description());
    project.setColor(request.color());
    project.setIcon(request.icon());
    project.changePublicId(uniquePublicId());
    entityValidator.validate(project);
    return projectMapper.toResponse(projectRepository.saveAndFlush(project));
  }

  @Transactional
  public ProjectResponse update(UUID id, ProjectRequest request, User owner) {
    Project project = getOwnedProject(id, owner);
    String name = request.name().strip();
    if (!name.equals(project.getName())) {
      userRepository.holdProjectNames(owner.getId());
      if (projectRepository.existsByOwnerIdAndNameIgnoreCaseAndIdNot(owner.getId(), name, id)) {
        throw duplicateName(name);
      }
    }
    project.setName(name);
    project.setDescription(request.description());
    project.setColor(request.color());
    project.setIcon(request.icon());
    return save(project);
  }

  @Transactional
  public ProjectResponse updateSettings(UUID id, ProjectSettingsRequest request, User owner) {
    Project project = getOwnedProject(id, owner);
    projectMapper.applySettings(request, project.getSettings());
    return saveForStreams(project);
  }

  @Transactional
  public ProjectResponse updateAuth(UUID id, AuthSettingsRequest request, User owner) {
    Project project = getOwnedProject(id, owner);
    projectMapper.applyAuth(request, project.getAuth());
    return saveForStreams(project);
  }

  /** Gives the project a new public URL; the previous one stops working immediately. */
  @Transactional
  public ProjectResponse regeneratePublicId(UUID id, User owner) {
    Project project = getOwnedProject(id, owner);
    // Find a free id before modifying the entity: the query would otherwise auto-flush it.
    project.changePublicId(uniquePublicId());
    return saveForStreams(project);
  }

  @Transactional
  public void delete(UUID id, User owner) {
    projectRepository.delete(getOwnedProject(id, owner));
    events.publishEvent(new StreamsChangedEvent(id));
  }

  /** Saves a change its streams answer with (address, auth, CORS, data): they take it after. */
  private ProjectResponse saveForStreams(Project project) {
    ProjectResponse saved = save(project);
    events.publishEvent(new StreamsChangedEvent(project.getId()));
    return saved;
  }

  /** Loads a project owned by the given user, or fails with 404. Shared with other services. */
  public Project getOwnedProject(UUID id, User owner) {
    return projectRepository
        .findByIdAndOwnerId(id, owner.getId())
        .orElseThrow(() -> ResourceNotFoundException.of("Project", id));
  }

  private ProjectResponse save(Project project) {
    entityValidator.validate(project);
    return projectMapper.toResponse(projectRepository.saveAndFlush(project));
  }

  private String uniquePublicId() {
    for (int attempt = 0; attempt < MAX_PUBLIC_ID_ATTEMPTS; attempt++) {
      String candidate = Project.randomPublicId();
      if (!projectRepository.existsByPublicId(candidate)) {
        return candidate;
      }
    }
    throw new IllegalStateException("Could not generate a unique public id");
  }

  private static ConflictException duplicateName(String name) {
    return new ConflictException("A project named '" + name + "' already exists");
  }
}
