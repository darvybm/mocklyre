package com.darvybm.mockupapi.service;

import com.darvybm.mockupapi.dto.webhook.WebhookContent;
import com.darvybm.mockupapi.dto.webhook.WebhookTrigger;
import com.darvybm.mockupapi.model.entity.MockWebhook;
import com.darvybm.mockupapi.repository.MockWebhookRepository;
import com.darvybm.mockupapi.webhook.WebhookJson;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** How webhooks meet the rest of a project: the resources and streams that trigger them. */
@Component
@RequiredArgsConstructor
public class WebhookLinks {

  private final MockWebhookRepository webhooks;
  private final WebhookJson json;

  /** The names of the webhooks a resource's changes trigger. */
  public List<String> listenersOfResource(UUID projectId, String basePath) {
    return webhooks.findAllByProjectIdOrderByCreatedAtAsc(projectId).stream()
        .filter(webhook ->
            json.trigger(webhook) instanceof WebhookTrigger.Resource resource
                && resource.resourcePath().equals(basePath))
        .map(MockWebhook::getName)
        .toList();
  }

  /** The names of the webhooks a stream's events trigger. */
  public List<String> listenersOfStream(UUID projectId, UUID streamId) {
    return webhooks.findAllByProjectIdOrderByCreatedAtAsc(projectId).stream()
        .filter(webhook ->
            json.trigger(webhook) instanceof WebhookTrigger.Stream stream
                && stream.streamId().equals(streamId))
        .map(MockWebhook::getName)
        .toList();
  }

  /**
   * Points the webhooks of a resource at its new path. An event type still the one their trigger
   * proposed ("books.created") follows the new path too.
   *
   * @return whether there were any
   */
  public boolean moveListeners(UUID projectId, String from, String to) {
    boolean moved = false;
    for (MockWebhook webhook : webhooks.findAllByProjectIdOrderByCreatedAtAsc(projectId)) {
      if (!(json.trigger(webhook) instanceof WebhookTrigger.Resource resource)
          || !resource.resourcePath().equals(from)) {
        continue;
      }
      webhook.setTriggerJson(json.write(resource.at(to)));
      WebhookContent content = json.content(webhook);
      String oldSlug = WebhookContent.slugOf(from) + ".";
      if (content.eventType().startsWith(oldSlug)
          && content.eventType().indexOf('.', oldSlug.length()) < 0) {
        webhook.setContentJson(
            json.write(
                content.withEventType(
                    WebhookContent.slugOf(to)
                        + "."
                        + content.eventType().substring(oldSlug.length()))));
      }
      moved = true;
    }
    return moved;
  }
}
