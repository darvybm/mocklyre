package com.darvybm.mocklyre.model.entity;

import com.darvybm.mocklyre.model.enums.AuthMode;
import com.darvybm.mocklyre.model.enums.HttpMethod;
import com.darvybm.mocklyre.validation.SingleDefaultResponse;
import com.darvybm.mocklyre.validation.ValidEndpointAuth;
import com.darvybm.mocklyre.validation.ValidPathTemplate;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Pattern;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.BatchSize;
import org.hibernate.annotations.Formula;

/** A hand-defined route of a project, answered by one of its responses. */
@Getter
@Setter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Entity
@EntityListeners(RoutesChangeListener.class)
@Table(
    name = "mock_endpoints",
    uniqueConstraints =
        @UniqueConstraint(
            name = "uk_endpoints_project_method_route",
            columnNames = {"project_id", "method", "route_key"}))
@SingleDefaultResponse
@ValidEndpointAuth
public class MockEndpoint extends BaseEntity {

  public static final int MAX_RESPONSES = 20;

  /** How many owners get their collection in one query, when several are read together. */
  static final int BATCH = 100;

  private static final Pattern PATH_PARAM = Pattern.compile("\\{[^}/]+}");

  @NotNull
  @Setter(AccessLevel.PACKAGE)
  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "project_id", nullable = false)
  private Project project;

  @NotBlank
  @Size(max = 100)
  @Column(nullable = false, length = 100)
  private String name;

  @Size(max = 1000)
  @Column(length = 1000)
  private String description;

  /** Name of the collection that groups it in the panel; null when it is in none. */
  @Size(max = 100)
  @Column(length = 100)
  private String collection;

  /** What it checks before answering (see EndpointChecks), as JSON; null for nothing. */
  @Column(name = "checks")
  private String checksJson;

  /** Sent by tests in X-Control-Key to read what it received and start its checks over. */
  @Column(name = "control_key", nullable = false, length = 40)
  private String controlKey = ControlKeys.next();

  @NotNull
  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 10)
  private HttpMethod method;

  @NotBlank
  @Size(max = 255)
  @ValidPathTemplate
  @Setter(AccessLevel.NONE)
  @Column(name = "path_template", nullable = false, length = 255)
  private String pathTemplate;

  /**
   * Path template with parameter names erased, e.g. {@code /users/{}}. Two endpoints with the same
   * method and route key would match the same requests, so the pair is unique per project.
   */
  @Setter(AccessLevel.NONE)
  @Column(name = "route_key", nullable = false, length = 255)
  private String routeKey;

  @Column(nullable = false)
  private boolean enabled = true;

  /** Optional moment after which the endpoint stops responding. */
  private Instant expiresAt;

  @NotNull
  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 20)
  private AuthMode authMode = AuthMode.INHERIT;

  /** The endpoint's own scheme and credentials, used only when the mode is {@code CUSTOM}. */
  @Valid @NotNull @Embedded private AuthSettings auth = new AuthSettings();

  @Valid
  @Size(max = MAX_RESPONSES)
  @Getter(AccessLevel.NONE)
  @Setter(AccessLevel.NONE)
  @OneToMany(mappedBy = "endpoint", cascade = CascadeType.ALL, orphanRemoval = true)
  @OrderBy("defaultResponse DESC, priority ASC")
  @BatchSize(size = BATCH)
  private List<EndpointResponse> responses = new ArrayList<>();

  /** Number of responses, computed in the same query to avoid loading the collection. */
  @Setter(AccessLevel.NONE)
  @Formula("(select count(*) from endpoint_responses r where r.endpoint_id = id)")
  private int responseCount;

  public MockEndpoint(String name, HttpMethod method, String pathTemplate) {
    this.name = name;
    this.method = method;
    setPathTemplate(pathTemplate);
  }

  public void setPathTemplate(String pathTemplate) {
    this.pathTemplate = pathTemplate == null ? null : pathTemplate.strip();
    this.routeKey = routeKeyOf(this.pathTemplate);
  }

  /** Erases parameter names so that equivalent templates share the same key. */
  public static String routeKeyOf(String pathTemplate) {
    return pathTemplate == null ? null : PATH_PARAM.matcher(pathTemplate).replaceAll("{}");
  }

  /** Removes every response; used when an endpoint is saved as a whole. */
  public void clearResponses() {
    responses.forEach(response -> response.setEndpoint(null));
    responses.clear();
  }

  public List<EndpointResponse> getResponses() {
    return Collections.unmodifiableList(responses);
  }

  public void addResponse(EndpointResponse response) {
    responses.add(response);
    response.setEndpoint(this);
  }

  public void removeResponse(EndpointResponse response) {
    responses.remove(response);
    response.setEndpoint(null);
  }

  public boolean isExpired(Instant now) {
    return expiresAt != null && !now.isBefore(expiresAt);
  }
}
