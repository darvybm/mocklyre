package com.darvybm.mocklyre.repository;

import com.darvybm.mocklyre.dto.response.EndpointCollectionResponse;
import com.darvybm.mocklyre.model.entity.MockEndpoint;
import com.darvybm.mocklyre.model.enums.HttpMethod;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MockEndpointRepository extends JpaRepository<MockEndpoint, UUID> {

  Page<MockEndpoint> findAllByProjectId(UUID projectId, Pageable pageable);

  Optional<MockEndpoint> findByIdAndProjectId(UUID id, UUID projectId);

  List<MockEndpoint> findAllByProjectIdAndEnabledTrue(UUID projectId);

  /** Endpoints whose path starts with the text given, wildcards in it taken literally. */
  List<MockEndpoint> findAllByProjectIdAndPathTemplateStartingWith(UUID projectId, String prefix);

  long countByProjectId(UUID projectId);

  /** Endpoints with a response that takes its data from the resource at a base path. */
  @Query(
      "select distinct e from MockEndpoint e join e.responses r"
          + " where e.project.id = :projectId and r.sourcePath = :basePath")
  List<MockEndpoint> findAllReading(
      @Param("projectId") UUID projectId, @Param("basePath") String basePath);

  boolean existsByProjectIdAndMethodAndRouteKey(UUID projectId, HttpMethod method, String routeKey);

  boolean existsByProjectIdAndMethodAndRouteKeyAndIdNot(
      UUID projectId, HttpMethod method, String routeKey, UUID id);

  /** The collections of a project with how many endpoints each groups, by name. */
  @Query(
      "select new com.darvybm.mocklyre.dto.response.EndpointCollectionResponse(e.collection,"
          + " count(e)) from MockEndpoint e where e.project.id = :projectId and e.collection is"
          + " not null group by e.collection order by lower(e.collection)")
  List<EndpointCollectionResponse> findCollections(@Param("projectId") UUID projectId);

  List<MockEndpoint> findAllByProjectIdAndCollection(UUID projectId, String collection);
}
