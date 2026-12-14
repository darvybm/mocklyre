package com.darvybm.mockupapi.connector;

import com.darvybm.mockupapi.config.WebhookProperties;
import com.darvybm.mockupapi.webhook.WebhookHttp;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import org.springframework.stereotype.Component;

/**
 * Whether connections may reach an address. They follow the webhooks' rule: localhost and private
 * networks are allowed unless MOCKUPAPI_WEBHOOKS_ALLOW_PRIVATE_TARGETS is false, as on a public
 * instance, so nobody uses the server to reach its own network.
 */
@Component
public class Network {

  private final boolean allowPrivate;

  public Network(WebhookProperties properties) {
    this.allowPrivate = properties.allowPrivateTargets();
  }

  /** Checks a host before connecting to it. */
  public void check(String host) {
    if (allowPrivate) {
      return;
    }
    try {
      for (InetAddress address : InetAddress.getAllByName(host)) {
        if (WebhookHttp.isPrivate(address)) {
          throw new ConnectorException(
              host + " is on a private network, which this server does not reach");
        }
      }
    } catch (UnknownHostException e) {
      throw new ConnectorException("Could not find " + host + ": unknown host", e);
    }
  }

  /** Checks the host of an address such as https://example.com or nats://host:4222. */
  public URI checkUrl(String url) {
    URI uri;
    try {
      uri = URI.create(url.strip());
    } catch (IllegalArgumentException e) {
      throw new ConnectorException("Not a valid address: " + url, e);
    }
    if (uri.getHost() == null) {
      throw new ConnectorException("Not a valid address: " + url);
    }
    check(uri.getHost());
    return uri;
  }

  /** Checks every host of a list such as "broker1:9092,broker2:9092". */
  public void checkHosts(String list) {
    for (String part : list.split(",")) {
      String trimmed = part.strip();
      if (trimmed.isEmpty()) {
        continue;
      }
      int colon = trimmed.lastIndexOf(':');
      check(colon > 0 ? trimmed.substring(0, colon) : trimmed);
    }
  }
}
