package com.darvybm.mockupapi.model.entity;

import com.darvybm.mockupapi.model.enums.WebhookStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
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
 * A request the project's mock API sends to the app being built when something happens. What
 * triggers it and how its requests are made are JSON documents (see the dto.webhook package).
 */
@Getter
@Setter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Entity
@Table(name = "webhooks")
public class MockWebhook extends BaseEntity {

  public static final int MAX_PER_PROJECT = 50;

  @Column(name = "project_id", nullable = false, updatable = false)
  private UUID projectId;

  @Column(nullable = false, length = 100)
  private String name;

  @Column(length = 40)
  private @Nullable String icon;

  @Column(nullable = false, length = 2048)
  private String url;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 20)
  private WebhookStatus status;

  @Column(name = "control_key", nullable = false, length = 40)
  private String controlKey;

  /** JSON of the WebhookTrigger. */
  @Column(name = "trigger", nullable = false)
  private String triggerJson;

  /** JSON of the WebhookContent. */
  @Column(name = "content", nullable = false)
  private String contentJson;

  /** JSON of the WebhookDeliverySettings. */
  @Column(name = "delivery", nullable = false)
  private String deliveryJson;

  /** JSON of the WebhookSignature, its secret included. */
  @Column(name = "signature", nullable = false)
  private String signatureJson;

  /** JSON of the WebhookChaos. */
  @Column(name = "chaos", nullable = false)
  private String chaosJson;

  public MockWebhook(UUID projectId) {
    this.projectId = projectId;
  }
}
