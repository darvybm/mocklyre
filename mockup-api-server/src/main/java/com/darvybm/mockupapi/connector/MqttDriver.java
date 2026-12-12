package com.darvybm.mockupapi.connector;

import static com.darvybm.mockupapi.connector.ConnectorField.PASSWORD;
import static com.darvybm.mockupapi.connector.ConnectorField.URL;
import static com.darvybm.mockupapi.connector.ConnectorField.USERNAME;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;
import org.eclipse.paho.client.mqttv3.MqttClient;
import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.eclipse.paho.client.mqttv3.MqttException;
import org.eclipse.paho.client.mqttv3.MqttMessage;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;
import org.springframework.stereotype.Component;

/**
 * MQTT 3.1.1: each event is published to the topic at QoS 1, so the broker acknowledges it. The
 * address is tcp://, ssl://, ws:// or wss://; mqtt:// and mqtts:// are taken as tcp:// and ssl://.
 */
@Component
public class MqttDriver implements ConnectorDriver {

  private final Network network;

  public MqttDriver(Network network) {
    this.network = network;
  }

  @Override
  public ConnectorKind.Driver driver() {
    return ConnectorKind.Driver.MQTT;
  }

  @Override
  public String test(ConnectionConfig config, Duration timeout) throws Exception {
    MqttClient client = connect(config, timeout);
    try {
      return "Connected to " + client.getServerURI();
    } finally {
      closeQuietly(client);
    }
  }

  @Override
  public Sink open(ConnectionConfig config, Duration timeout) throws Exception {
    MqttClient client = connect(config, timeout);
    return new Sink() {
      @Override
      public void send(Outgoing outgoing) throws Exception {
        for (Outgoing.Item item : outgoing.items()) {
          MqttMessage message = new MqttMessage(item.json().getBytes(StandardCharsets.UTF_8));
          message.setQos(1);
          client.publish(outgoing.target(), message);
        }
      }

      @Override
      public void close() {
        closeQuietly(client);
      }
    };
  }

  static String serverUri(String url) {
    String trimmed = url.strip();
    if (trimmed.startsWith("mqtt://")) {
      return "tcp://" + trimmed.substring(7);
    }
    if (trimmed.startsWith("mqtts://")) {
      return "ssl://" + trimmed.substring(8);
    }
    return trimmed.contains("://") ? trimmed : "tcp://" + trimmed;
  }

  private MqttClient connect(ConnectionConfig config, Duration timeout) throws Exception {
    String uri = serverUri(config.required(URL));
    network.checkUrl(uri);
    MqttClient client =
        new MqttClient(
            uri,
            "mockeus-" + UUID.randomUUID().toString().substring(0, 8),
            new MemoryPersistence());
    MqttConnectOptions options = new MqttConnectOptions();
    options.setCleanSession(true);
    options.setAutomaticReconnect(false);
    options.setConnectionTimeout(Math.max(1, (int) timeout.toSeconds()));
    options.setMqttVersion(MqttConnectOptions.MQTT_VERSION_3_1_1);
    if (config.text(USERNAME) != null) {
      options.setUserName(config.text(USERNAME));
      String password = config.text(PASSWORD);
      options.setPassword((password == null ? "" : password).toCharArray());
    }
    client.setTimeToWait(timeout.toMillis());
    try {
      client.connect(options);
      return client;
    } catch (MqttException e) {
      closeQuietly(client);
      if (e.getReasonCode() == MqttException.REASON_CODE_FAILED_AUTHENTICATION
          || e.getReasonCode() == MqttException.REASON_CODE_NOT_AUTHORIZED) {
        throw new ConnectorException("Authentication failed: the credentials were rejected", e);
      }
      throw new ConnectorException(
          "Could not reach " + uri + ": " + ConnectorException.describe(e), e);
    }
  }

  private static void closeQuietly(MqttClient client) {
    try {
      if (client.isConnected()) {
        client.disconnect(1_000);
      }
      client.close(true);
    } catch (MqttException e) {
      // Already gone.
    }
  }
}
