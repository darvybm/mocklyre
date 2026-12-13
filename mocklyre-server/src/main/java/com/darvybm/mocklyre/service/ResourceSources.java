package com.darvybm.mocklyre.service;

import com.darvybm.mocklyre.dto.request.EndpointRequest;
import com.darvybm.mocklyre.dto.request.ListFormat;
import com.darvybm.mocklyre.dto.request.ResourceFieldDto;
import com.darvybm.mocklyre.dto.request.ResponseRequest;
import com.darvybm.mocklyre.dto.request.ResponseSource;
import com.darvybm.mocklyre.exception.InvalidField;
import com.darvybm.mocklyre.exception.InvalidFieldsException;
import com.darvybm.mocklyre.model.entity.EndpointResponse;
import com.darvybm.mocklyre.model.entity.MockEndpoint;
import com.darvybm.mocklyre.model.entity.MockResource;
import com.darvybm.mocklyre.repository.MockEndpointRepository;
import com.darvybm.mocklyre.repository.MockResourceRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * How endpoints meet resources: the responses that take their data from a resource, and the list
 * format a resource may have of its own. Both are kept as JSON next to their entity.
 *
 * <p>A response points to a resource by its base path, as streams do: it follows the resource when
 * the path changes, and the resource cannot be deleted while a response reads it.
 */
@Component
@RequiredArgsConstructor
public class ResourceSources {

  private final JsonMapper jsonMapper;
  private final MockEndpointRepository endpoints;
  private final MockResourceRepository resources;
  private final ResourceData data;

  public @Nullable ResponseSource source(EndpointResponse response) {
    String json = response.getSourceJson();
    return response.getSourcePath() == null || json == null
        ? null
        : jsonMapper.readValue(json, ResponseSource.class);
  }

  public void setSource(EndpointResponse response, @Nullable ResponseSource source) {
    response.setSourcePath(source == null ? null : source.resourcePath());
    response.setSourceJson(source == null ? null : jsonMapper.writeValueAsString(source));
  }

  public @Nullable ListFormat listFormat(MockResource resource) {
    String json = resource.getListFormatJson();
    return json == null ? null : jsonMapper.readValue(json, ListFormat.class);
  }

  public void setListFormat(MockResource resource, @Nullable ListFormat format) {
    resource.setListFormatJson(format == null ? null : jsonMapper.writeValueAsString(format));
  }

  /** The endpoints whose responses read a resource, as "GET /users/me", in path order. */
  public List<String> readersOf(UUID projectId, String basePath) {
    return endpoints.findAllReading(projectId, basePath).stream()
        .map(endpoint -> endpoint.getMethod() + " " + endpoint.getPathTemplate())
        .sorted()
        .toList();
  }

  /** Points the responses that read a resource at its new path; true when there were any. */
  public boolean moveReaders(UUID projectId, String from, String to) {
    List<MockEndpoint> readers = endpoints.findAllReading(projectId, from);
    for (MockEndpoint endpoint : readers) {
      for (EndpointResponse response : endpoint.getResponses()) {
        ResponseSource source = source(response);
        if (source != null && from.equals(source.resourcePath())) {
          setSource(response, source.withResourcePath(to));
        }
      }
    }
    endpoints.saveAll(readers);
    return !readers.isEmpty();
  }

  /**
   * Refuses responses that read what the project does not have: a resource, the fields they filter
   * by or return, or the id of the record they work on.
   */
  public void requireValid(UUID projectId, EndpointRequest request) {
    List<InvalidField> problems = new ArrayList<>();
    List<ResponseRequest> responses = request.responses();
    for (int i = 0; i < responses.size(); i++) {
      ResponseSource source = responses.get(i).source();
      if (source != null) {
        problems.addAll(problems(projectId, source, "responses[" + i + "].source"));
      }
    }
    if (!problems.isEmpty()) {
      throw new InvalidFieldsException(problems);
    }
  }

  private List<InvalidField> problems(UUID projectId, ResponseSource source, String at) {
    List<InvalidField> problems = new ArrayList<>();
    Optional<MockResource> resource =
        resources.findByProjectIdAndBasePath(projectId, source.resourcePath());
    if (resource.isEmpty()) {
      problems.add(
          new InvalidField(at + ".resourcePath", "no resource of the project has this path"));
      return problems;
    }
    Set<String> names =
        data.fields(resource.get()).stream()
            .map(ResourceFieldDto::name)
            .collect(Collectors.toSet());
    if (source.action().onRecord() && (source.key() == null || source.key().isBlank())) {
      problems.add(new InvalidField(at + ".key", "say which record, such as {{request.path.id}}"));
    }
    if (source.filters() != null) {
      for (ResponseSource.Filter filter : source.filters()) {
        if (!names.contains(filter.field())) {
          problems.add(new InvalidField(at + ".filters", "no field is named " + filter.field()));
        }
      }
    }
    if (source.fields() != null) {
      for (String field : source.fields()) {
        if (!names.contains(field)) {
          problems.add(new InvalidField(at + ".fields", "no field is named " + field));
        }
      }
    }
    return problems;
  }
}
