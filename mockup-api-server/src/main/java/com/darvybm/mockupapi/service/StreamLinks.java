package com.darvybm.mockupapi.service;

import com.darvybm.mockupapi.dto.request.StreamPaths;
import com.darvybm.mockupapi.exception.PathInUseException;
import com.darvybm.mockupapi.exception.PathInUseException.Owner;
import com.darvybm.mockupapi.model.entity.MockEndpoint;
import com.darvybm.mockupapi.model.entity.MockResource;
import com.darvybm.mockupapi.model.entity.MockStream;
import com.darvybm.mockupapi.model.enums.StreamSource;
import com.darvybm.mockupapi.repository.MockEndpointRepository;
import com.darvybm.mockupapi.repository.MockResourceRepository;
import com.darvybm.mockupapi.repository.MockStreamRepository;
import com.darvybm.mockupapi.stream.StreamJson;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * How streams meet the rest of a project: the paths they own and the resources they read.
 *
 * <p>A stream owns its path, for every method, and everything under {@code {path}/_control}. Its
 * path cannot be the same as an endpoint's or a resource's, nor can theirs fall under its control
 * endpoints. A route with a parameter where the stream has a fixed segment does not clash: as
 * between endpoints, the fixed path is the more specific one and wins, so a stream at {@code
 * /orders/live} sits next to the resource {@code /orders} and its {@code /orders/{id}}.
 */
@Component
@RequiredArgsConstructor
public class StreamLinks {

  private final MockStreamRepository streams;
  private final MockEndpointRepository endpoints;
  private final MockResourceRepository resources;
  private final StreamJson json;

  /** Whether a request to {@code route} would reach the stream at {@code streamPath}. */
  static boolean owns(String streamPath, String route) {
    String control = streamPath + StreamPaths.CONTROL;
    return route.equals(streamPath) || route.equals(control) || route.startsWith(control + "/");
  }

  /** Fails when an endpoint or a resource already answers at a stream's path. */
  public void requireFreeForStream(UUID projectId, String path) {
    for (MockEndpoint endpoint :
        endpoints.findAllByProjectIdAndPathTemplateStartingWith(projectId, path)) {
      if (owns(path, endpoint.getPathTemplate())) {
        throw new PathInUseException(
            Owner.ENDPOINT, endpoint.getMethod() + " " + endpoint.getPathTemplate());
      }
    }
    for (MockResource resource : resources.findAllByProjectIdOrderByBasePathAsc(projectId)) {
      if (owns(path, resource.getBasePath())) {
        throw new PathInUseException(Owner.RESOURCE, resource.getBasePath());
      }
    }
  }

  /** Fails when a stream already answers at an endpoint's or a resource's path. */
  public void requireFreeOfStreams(UUID projectId, String route) {
    for (MockStream stream : streams.findAllByProjectIdOrderByCreatedAtAsc(projectId)) {
      if (owns(stream.getPath(), route)) {
        throw new PathInUseException(Owner.STREAM, stream.getPath());
      }
    }
  }

  public boolean freeOfStreams(UUID projectId, String route) {
    return streams.findAllByProjectIdOrderByCreatedAtAsc(projectId).stream()
        .noneMatch(stream -> owns(stream.getPath(), route));
  }

  /** The paths of the streams that send a resource's records. */
  public List<String> readersOf(UUID projectId, String basePath) {
    return readers(projectId, basePath).stream().map(MockStream::getPath).toList();
  }

  /** Points the streams that read a resource at its new path; true when there were any. */
  public boolean moveReaders(UUID projectId, String from, String to) {
    List<MockStream> readers = readers(projectId, from);
    for (MockStream stream : readers) {
      stream.setDefinitionJson(json.write(json.definition(stream).withResourcePath(to)));
    }
    streams.saveAll(readers);
    return !readers.isEmpty();
  }

  private List<MockStream> readers(UUID projectId, String basePath) {
    return streams.findAllByProjectIdOrderByCreatedAtAsc(projectId).stream()
        .filter(stream -> stream.getSource() == StreamSource.RESOURCE)
        .filter(stream -> basePath.equals(json.definition(stream).resourcePath()))
        .toList();
  }
}
