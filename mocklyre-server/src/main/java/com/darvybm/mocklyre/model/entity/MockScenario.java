package com.darvybm.mocklyre.model.entity;

import com.darvybm.mocklyre.model.enums.ScenarioAuth;
import com.darvybm.mocklyre.model.enums.ScenarioPreset;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.jspecify.annotations.Nullable;

/**
 * A situation that changes several parts of a project at once: its data, the network, access,
 * forced responses, streams and webhooks. Its parts are JSON documents (see the dto.scenario
 * package); a part left null changes nothing.
 */
@Getter
@Setter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Entity
@EntityListeners(RoutesChangeListener.class)
@Table(name = "scenarios")
public class MockScenario extends BaseEntity {

  public static final int MAX_PER_PROJECT = 20;

  @Column(name = "project_id", nullable = false, updatable = false)
  private UUID projectId;

  @Column(nullable = false, length = 80)
  private String name;

  @Column(nullable = false, length = 40)
  private String slug;

  @Column(nullable = false)
  private boolean active;

  @Enumerated(EnumType.STRING)
  @Column(length = 30)
  private @Nullable ScenarioPreset preset;

  /** JSON of the ScenarioData; its records are those of the dataset named by this id. */
  @Column(name = "data")
  private @Nullable String dataJson;

  /** JSON of the ScenarioNetwork. */
  @Column(name = "network")
  private @Nullable String networkJson;

  @Enumerated(EnumType.STRING)
  @Column(length = 20)
  private @Nullable ScenarioAuth auth;

  /**
   * Whether the latency, failures and chaos of endpoints, resources, streams and webhooks are left
   * out while it serves, so only its own apply; otherwise they add up.
   */
  @Column(name = "ignore_own_chaos", nullable = false)
  private boolean ignoreOwnChaos;

  /** JSON list of ScenarioEndpointOverride. */
  @Column(name = "endpoints", nullable = false)
  private String endpointsJson;

  /** JSON list of ScenarioStreamOverride. */
  @Column(name = "streams", nullable = false)
  private String streamsJson;

  /** JSON list of ScenarioWebhookOverride. */
  @Column(name = "webhooks", nullable = false)
  private String webhooksJson;

  public MockScenario(UUID projectId) {
    this.projectId = projectId;
  }

  /** The dataset its records are kept in, when it has data of its own. */
  public UUID dataset() {
    return getId();
  }
}
