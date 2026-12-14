package com.darvybm.mockupapi.webhook;

import com.darvybm.mockupapi.dto.scenario.ScenarioWebhookOverride;
import com.darvybm.mockupapi.dto.webhook.WebhookChaos;
import com.darvybm.mockupapi.dto.webhook.WebhookContent;
import com.darvybm.mockupapi.dto.webhook.WebhookDeliverySettings;
import com.darvybm.mockupapi.dto.webhook.WebhookSignature;
import com.darvybm.mockupapi.dto.webhook.WebhookTrigger;
import com.darvybm.mockupapi.engine.Resolution.ProjectContext;
import com.darvybm.mockupapi.engine.WireNames;
import com.darvybm.mockupapi.model.enums.WebhookStatus;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * A webhook as the live side runs it.
 *
 * @param publicId the public id of its project, whose mock API its control endpoints are under
 * @param resourceId the resource a resource trigger names; null when it is gone or not one
 * @param names how the project's mock API writes property names, for a record's data
 * @param dataset the records it reads: the real ones, or those of the active scenario
 * @param scenario what the active scenario changes in it, when it changes something
 */
public record WebhookSetup(
    UUID id,
    UUID projectId,
    String publicId,
    ProjectContext context,
    String name,
    String url,
    WebhookStatus status,
    String controlKey,
    WebhookTrigger trigger,
    WebhookContent content,
    WebhookDeliverySettings delivery,
    WebhookSignature signature,
    WebhookChaos chaos,
    @Nullable UUID resourceId,
    WireNames names,
    UUID dataset,
    @Nullable ScenarioWebhookOverride scenario) {

  public boolean active() {
    return status == WebhookStatus.ACTIVE;
  }
}
