package com.darvybm.mockupapi.service;

import com.darvybm.mockupapi.dto.request.WebhookRequest;
import com.darvybm.mockupapi.dto.request.WebhookUpdateRequest;
import com.darvybm.mockupapi.dto.response.WebhookDeliveryDetailResponse;
import com.darvybm.mockupapi.dto.response.WebhookDeliveryPage;
import com.darvybm.mockupapi.dto.response.WebhookDeliveryResponse;
import com.darvybm.mockupapi.dto.response.WebhookDetailResponse;
import com.darvybm.mockupapi.dto.response.WebhookSummaryResponse;
import com.darvybm.mockupapi.dto.webhook.WebhookChaos;
import com.darvybm.mockupapi.dto.webhook.WebhookContent;
import com.darvybm.mockupapi.dto.webhook.WebhookDeliverySettings;
import com.darvybm.mockupapi.dto.webhook.WebhookRetries;
import com.darvybm.mockupapi.dto.webhook.WebhookRule;
import com.darvybm.mockupapi.dto.webhook.WebhookSignature;
import com.darvybm.mockupapi.dto.webhook.WebhookTrigger;
import com.darvybm.mockupapi.dto.webhook.WebhookVariant;
import com.darvybm.mockupapi.exception.BusinessRuleException;
import com.darvybm.mockupapi.exception.InvalidField;
import com.darvybm.mockupapi.exception.InvalidFieldsException;
import com.darvybm.mockupapi.exception.ResourceNotFoundException;
import com.darvybm.mockupapi.model.entity.MockWebhook;
import com.darvybm.mockupapi.model.entity.User;
import com.darvybm.mockupapi.model.enums.WebhookDeliveryOutcome;
import com.darvybm.mockupapi.model.enums.WebhookSignatureStyle;
import com.darvybm.mockupapi.model.enums.WebhookStatus;
import com.darvybm.mockupapi.repository.MockResourceRepository;
import com.darvybm.mockupapi.repository.MockStreamRepository;
import com.darvybm.mockupapi.repository.MockWebhookRepository;
import com.darvybm.mockupapi.webhook.WebhookAttempt;
import com.darvybm.mockupapi.webhook.WebhookHttp;
import com.darvybm.mockupapi.webhook.WebhookJson;
import com.darvybm.mockupapi.webhook.WebhookRuntime;
import com.darvybm.mockupapi.webhook.WebhookStore;
import com.darvybm.mockupapi.webhook.WebhooksChangedEvent;
import java.net.URI;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The webhooks of a project, as the console makes and reads them. */
@Service
@RequiredArgsConstructor
public class WebhookService {

  static final Pattern HEADER = Pattern.compile("^[A-Za-z0-9-]{1,100}$");
  static final Pattern RULE_KEY = Pattern.compile("^\\$(\\.[A-Za-z_][A-Za-z0-9_-]*|\\[\\d+])*$");
  static final int MAX_VARIANTS = 20;
  static final int MAX_RULES = 20;
  static final int MAX_HEADERS = 50;
  static final int MAX_BODY = 60_000;
  static final int MAX_TYPE = 200;
  private static final String ALPHANUMERIC =
      "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";
  private static final SecureRandom RANDOM = new SecureRandom();

  private final MockWebhookRepository webhooks;
  private final MockResourceRepository resources;
  private final MockStreamRepository streams;
  private final ProjectService projectService;
  private final WebhookJson json;
  private final WebhookStore store;
  private final WebhookHttp http;
  private final WebhookRuntime runtime;
  private final ApplicationEventPublisher events;
  private final Clock clock;

  @Transactional(readOnly = true)
  public List<WebhookSummaryResponse> list(UUID projectId, User owner) {
    projectService.getOwnedProject(projectId, owner);
    List<MockWebhook> all = webhooks.findAllByProjectIdOrderByCreatedAtAsc(projectId);
    Map<UUID, WebhookStore.Stats> stats =
        store.stats(all.stream().map(MockWebhook::getId).toList(), clock.instant(), zone());
    return all.stream().map(webhook -> summary(webhook, stats.get(webhook.getId()))).toList();
  }

  @Transactional
  public WebhookSummaryResponse create(UUID projectId, WebhookRequest request, User owner) {
    projectService.getOwnedProject(projectId, owner);
    List<InvalidField> problems = new ArrayList<>();
    checkUrl(request.url(), problems);
    checkTrigger(projectId, request.trigger(), problems);
    if (!problems.isEmpty()) {
      throw new InvalidFieldsException(problems);
    }
    if (webhooks.countByProjectId(projectId) >= MockWebhook.MAX_PER_PROJECT) {
      throw new BusinessRuleException(
          "A project can have at most " + MockWebhook.MAX_PER_PROJECT + " webhooks");
    }
    MockWebhook webhook = new MockWebhook(projectId);
    webhook.setName(request.name().strip());
    webhook.setIcon(request.icon());
    webhook.setUrl(request.url().strip());
    webhook.setStatus(request.status());
    webhook.setControlKey(newControlKey());
    webhook.setTriggerJson(json.write(request.trigger()));
    webhook.setContentJson(json.write(WebhookContent.defaultFor(request.trigger())));
    webhook.setDeliveryJson(json.write(WebhookDeliverySettings.DEFAULT));
    webhook.setSignatureJson(
        json.write(
            new WebhookSignature(
                true,
                WebhookSignatureStyle.TIMESTAMPED,
                WebhookSignature.DEFAULT_HEADER,
                newSecret())));
    webhook.setChaosJson(json.write(WebhookChaos.NONE));
    MockWebhook saved = webhooks.saveAndFlush(webhook);
    changed(projectId);
    return summary(saved, null);
  }

  @Transactional(readOnly = true)
  public WebhookDetailResponse get(UUID projectId, UUID id, User owner) {
    return detail(owned(projectId, id, owner));
  }

  @Transactional
  public WebhookDetailResponse update(
      UUID projectId, UUID id, WebhookUpdateRequest request, User owner) {
    MockWebhook webhook = owned(projectId, id, owner);
    List<InvalidField> problems = new ArrayList<>();
    checkUrl(request.url(), problems);
    checkTrigger(projectId, request.trigger(), problems);
    checkContent(request.content(), problems);
    checkDelivery(request.delivery(), problems);
    checkSignature(request.signature(), problems);
    checkChaos(request.chaos(), problems);
    if (!problems.isEmpty()) {
      throw new InvalidFieldsException(problems);
    }
    // The secret only changes when it is rotated.
    WebhookSignature signature = request.signature().withSecret(json.signature(webhook).secret());
    webhook.setName(request.name().strip());
    webhook.setIcon(request.icon());
    webhook.setUrl(request.url().strip());
    webhook.setTriggerJson(json.write(request.trigger()));
    webhook.setContentJson(json.write(request.content()));
    webhook.setDeliveryJson(json.write(request.delivery()));
    webhook.setSignatureJson(json.write(signature));
    webhook.setChaosJson(json.write(request.chaos()));
    MockWebhook saved = webhooks.saveAndFlush(webhook);
    changed(projectId);
    return detail(saved);
  }

  @Transactional
  public WebhookSummaryResponse setStatus(
      UUID projectId, UUID id, WebhookStatus status, User owner) {
    MockWebhook webhook = owned(projectId, id, owner);
    webhook.setStatus(status);
    MockWebhook saved = webhooks.saveAndFlush(webhook);
    changed(projectId);
    return summary(saved, null);
  }

  /** Pauses or resumes a webhook from its control endpoints, which its key already let in. */
  @Transactional
  public void controlStatus(UUID projectId, UUID id, WebhookStatus status) {
    MockWebhook webhook =
        webhooks
            .findByIdAndProjectId(id, projectId)
            .orElseThrow(() -> ResourceNotFoundException.of("Webhook", id));
    if (webhook.getStatus() != status) {
      webhook.setStatus(status);
      webhooks.saveAndFlush(webhook);
      changed(projectId);
    }
  }

  @Transactional
  public void delete(UUID projectId, UUID id, User owner) {
    webhooks.delete(owned(projectId, id, owner));
    changed(projectId);
  }

  @Transactional
  public WebhookDetailResponse rotateSecret(UUID projectId, UUID id, User owner) {
    MockWebhook webhook = owned(projectId, id, owner);
    webhook.setSignatureJson(json.write(json.signature(webhook).withSecret(newSecret())));
    MockWebhook saved = webhooks.saveAndFlush(webhook);
    changed(projectId);
    return detail(saved);
  }

  @Transactional
  public WebhookDetailResponse rotateControlKey(UUID projectId, UUID id, User owner) {
    MockWebhook webhook = owned(projectId, id, owner);
    webhook.setControlKey(newControlKey());
    MockWebhook saved = webhooks.saveAndFlush(webhook);
    changed(projectId);
    return detail(saved);
  }

  // ------------------------------------------------------------------ deliveries

  /** Sends the webhook's event now, whatever its trigger and even when paused. */
  public WebhookDeliveryResponse send(UUID projectId, UUID id, User owner) {
    owned(projectId, id, owner);
    return runtime.sendNow(projectId, id).summary();
  }

  public WebhookDeliveryPage deliveries(
      UUID projectId,
      UUID id,
      @Nullable WebhookDeliveryOutcome outcome,
      @Nullable String q,
      int page,
      int size,
      User owner) {
    owned(projectId, id, owner);
    return store.page(
        id, outcome, q == null ? "" : q.strip(), Math.max(0, page), Math.clamp(size, 1, 100));
  }

  public WebhookDeliveryDetailResponse delivery(
      UUID projectId, UUID id, UUID deliveryId, User owner) {
    owned(projectId, id, owner);
    WebhookAttempt attempt =
        store
            .attempt(id, deliveryId)
            .orElseThrow(() -> ResourceNotFoundException.of("Delivery", deliveryId));
    return new WebhookDeliveryDetailResponse(
        attempt.id(),
        attempt.eventId(),
        attempt.eventType(),
        attempt.at(),
        attempt.attempt(),
        attempt.maxAttempts(),
        attempt.statusCode(),
        attempt.durationMs(),
        attempt.outcome(),
        attempt.manual(),
        attempt.chaos(),
        attempt.request(),
        attempt.response(),
        store.attemptsOf(id, attempt.eventId()).stream().map(WebhookAttempt::summary).toList(),
        attempt.nextAttemptAt());
  }

  /** Sends a delivery's event again, as one more attempt by hand. */
  public WebhookDeliveryResponse redeliver(UUID projectId, UUID id, UUID deliveryId, User owner) {
    owned(projectId, id, owner);
    return runtime
        .redeliver(projectId, id, deliveryId)
        .orElseThrow(() -> ResourceNotFoundException.of("Delivery", deliveryId))
        .summary();
  }

  // ------------------------------------------------------------------ checks

  private void checkUrl(String url, List<InvalidField> problems) {
    URI uri;
    try {
      uri = URI.create(url.strip());
    } catch (IllegalArgumentException e) {
      uri = null;
    }
    if (uri == null
        || uri.getHost() == null
        || !("http".equalsIgnoreCase(uri.getScheme())
            || "https".equalsIgnoreCase(uri.getScheme()))) {
      problems.add(new InvalidField("url", "must be an http or https address"));
    } else if (!http.allowsPrivate() && !http.reachable(uri)) {
      problems.add(new InvalidField("url", "must be a public address on this server"));
    }
  }

  private void checkTrigger(UUID projectId, WebhookTrigger trigger, List<InvalidField> problems) {
    switch (trigger) {
      case WebhookTrigger.Resource resource -> {
        if (resource.resourcePath() == null
            || resources.findAllByProjectIdOrderByBasePathAsc(projectId).stream()
                .noneMatch(found -> found.getBasePath().equals(resource.resourcePath()))) {
          problems.add(
              new InvalidField("trigger.resourcePath", "must be a resource of the project"));
        }
        if (resource.events().isEmpty()) {
          problems.add(new InvalidField("trigger.events", "must have at least one event"));
        }
      }
      case WebhookTrigger.Stream stream -> {
        if (stream.streamId() == null
            || streams.findByIdAndProjectId(stream.streamId(), projectId).isEmpty()) {
          problems.add(new InvalidField("trigger.streamId", "must be a stream of the project"));
        }
        if (stream.eventType() != null && stream.eventType().length() > MAX_TYPE) {
          problems.add(new InvalidField("trigger.eventType", "must be up to 200 characters"));
        }
      }
      case WebhookTrigger.Schedule schedule -> {
        if (schedule.everySeconds() < WebhookTrigger.EVERY_MIN
            || schedule.everySeconds() > WebhookTrigger.EVERY_MAX) {
          problems.add(
              new InvalidField(
                  "trigger.everySeconds",
                  "must be between "
                      + WebhookTrigger.EVERY_MIN
                      + " and "
                      + WebhookTrigger.EVERY_MAX
                      + " seconds"));
        }
      }
      case WebhookTrigger.Manual manual -> {}
    }
  }

  private static void checkContent(WebhookContent content, List<InvalidField> problems) {
    if (content.eventType() == null
        || content.eventType().isBlank()
        || content.eventType().length() > MAX_TYPE) {
      problems.add(new InvalidField("content.eventType", "is required, up to 200 characters"));
    }
    if (content.envelope() == null) {
      problems.add(new InvalidField("content.envelope", "is required"));
    }
    if (content.body() != null && content.body().length() > MAX_BODY) {
      problems.add(new InvalidField("content.body", "must be up to 60000 characters"));
    }
    if (content.headers().size() > MAX_HEADERS) {
      problems.add(new InvalidField("content.headers", "must be up to 50 headers"));
    }
    content
        .headers()
        .forEach((name, value) -> {
          if (!HEADER.matcher(name).matches() || value == null || value.length() > 2000) {
            problems.add(
                new InvalidField(
                    "content.headers",
                    "must have names of letters, digits and hyphens, and values up to 2000"
                        + " characters"));
          }
        });
    if (content.variants().size() > MAX_VARIANTS) {
      problems.add(new InvalidField("content.variants", "must be up to 20 variants"));
    }
    for (int i = 0; i < content.variants().size(); i++) {
      WebhookVariant variant = content.variants().get(i);
      String at = "content.variants[" + i + "]";
      if (variant.name() == null || variant.name().isBlank() || variant.name().length() > 100) {
        problems.add(new InvalidField(at + ".name", "is required, up to 100 characters"));
      }
      if (variant.eventType() == null || variant.eventType().length() > MAX_TYPE) {
        problems.add(new InvalidField(at + ".eventType", "must be up to 200 characters"));
      }
      if (variant.body() != null && variant.body().length() > MAX_BODY) {
        problems.add(new InvalidField(at + ".body", "must be up to 60000 characters"));
      }
      if (variant.matchMode() == null) {
        problems.add(new InvalidField(at + ".matchMode", "is required"));
      }
      if (variant.rules().size() > MAX_RULES) {
        problems.add(new InvalidField(at + ".rules", "must be up to 20 rules"));
      }
      for (WebhookRule rule : variant.rules()) {
        if (rule.key() == null || !RULE_KEY.matcher(rule.key()).matches()) {
          problems.add(
              new InvalidField(at + ".rules", "must have keys such as $.amount or $.items[0]"));
          break;
        }
        if (rule.operator() == null) {
          problems.add(new InvalidField(at + ".rules", "must have an operator"));
          break;
        }
      }
    }
  }

  private static void checkDelivery(WebhookDeliverySettings delivery, List<InvalidField> problems) {
    if (delivery.method() == null) {
      problems.add(new InvalidField("delivery.method", "is required"));
    }
    if (delivery.delayMinMs() < 0
        || delivery.delayMaxMs() < delivery.delayMinMs()
        || delivery.delayMaxMs() > 300_000) {
      problems.add(
          new InvalidField("delivery.delayMinMs", "must be a range between 0 and 300000 ms"));
    }
    if (delivery.timeoutMs() < 1_000 || delivery.timeoutMs() > 60_000) {
      problems.add(new InvalidField("delivery.timeoutMs", "must be between 1000 and 60000 ms"));
    }
    WebhookRetries retries = delivery.retries();
    if (retries == null) {
      problems.add(new InvalidField("delivery.retries", "is required"));
    } else if (retries.enabled()
        && (retries.maxAttempts() < 2
            || retries.maxAttempts() > 10
            || retries.initialDelaySeconds() < 1
            || retries.initialDelaySeconds() > 86_400
            || retries.multiplier() < 1
            || retries.multiplier() > 10)) {
      problems.add(
          new InvalidField(
              "delivery.retries",
              "must have 2 to 10 attempts, a first wait of 1 to 86400 seconds and a multiplier"
                  + " of 1 to 10"));
    }
  }

  private static void checkSignature(WebhookSignature signature, List<InvalidField> problems) {
    if (signature.style() == null) {
      problems.add(new InvalidField("signature.style", "is required"));
    }
    if (signature.enabled()
        && (signature.header() == null || !HEADER.matcher(signature.header()).matches())) {
      problems.add(
          new InvalidField(
              "signature.header", "must be a header name of letters, digits and hyphens"));
    }
  }

  private static void checkChaos(WebhookChaos chaos, List<InvalidField> problems) {
    int[] percents = {
      chaos.duplicatePercent(),
      chaos.outOfOrderPercent(),
      chaos.delayPercent(),
      chaos.invalidSignaturePercent(),
      chaos.brokenJsonPercent(),
      chaos.missingFieldsPercent()
    };
    for (int percent : percents) {
      if (percent < 1 || percent > 100) {
        problems.add(new InvalidField("chaos", "must have percentages between 1 and 100"));
        break;
      }
    }
    if (chaos.delayMs() < 1_000 || chaos.delayMs() > 300_000) {
      problems.add(new InvalidField("chaos.delayMs", "must be between 1 and 300 seconds"));
    }
    if (chaos.burstSize() < 2 || chaos.burstSize() > 100) {
      problems.add(new InvalidField("chaos.burstSize", "must be between 2 and 100"));
    }
  }

  // ------------------------------------------------------------------ helpers

  private MockWebhook owned(UUID projectId, UUID id, User owner) {
    projectService.getOwnedProject(projectId, owner);
    return webhooks
        .findByIdAndProjectId(id, projectId)
        .orElseThrow(() -> ResourceNotFoundException.of("Webhook", id));
  }

  private void changed(UUID projectId) {
    events.publishEvent(new WebhooksChangedEvent(projectId));
  }

  private static ZoneId zone() {
    return ZoneId.systemDefault();
  }

  private WebhookSummaryResponse summary(MockWebhook webhook, WebhookStore.@Nullable Stats stats) {
    WebhookStore.Stats own =
        stats != null
            ? stats
            : store.stats(List.of(webhook.getId()), clock.instant(), zone()).get(webhook.getId());
    return new WebhookSummaryResponse(
        webhook.getId(),
        webhook.getName(),
        webhook.getIcon(),
        webhook.getUrl(),
        webhook.getStatus(),
        json.trigger(webhook),
        own.today(),
        own.recent(),
        own.last(),
        webhook.getUpdatedAt());
  }

  private WebhookDetailResponse detail(MockWebhook webhook) {
    WebhookSummaryResponse summary = summary(webhook, null);
    return new WebhookDetailResponse(
        summary.id(),
        summary.name(),
        summary.icon(),
        summary.url(),
        summary.status(),
        summary.trigger(),
        summary.deliveriesToday(),
        summary.recent(),
        summary.lastDelivery(),
        summary.updatedAt(),
        json.content(webhook),
        json.delivery(webhook),
        json.signature(webhook),
        json.chaos(webhook),
        webhook.getControlKey());
  }

  private static String newSecret() {
    return "whsec_" + random(32);
  }

  private static String newControlKey() {
    return "ck_" + random(24);
  }

  private static String random(int length) {
    StringBuilder text = new StringBuilder(length);
    for (int i = 0; i < length; i++) {
      text.append(ALPHANUMERIC.charAt(RANDOM.nextInt(ALPHANUMERIC.length())));
    }
    return text.toString();
  }
}
