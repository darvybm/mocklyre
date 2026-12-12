package com.darvybm.mockupapi.connector;

import static com.darvybm.mockupapi.connector.ConnectorField.HOST;
import static com.darvybm.mockupapi.connector.ConnectorField.PASSWORD;
import static com.darvybm.mockupapi.connector.ConnectorField.PORT;
import static com.darvybm.mockupapi.connector.ConnectorField.TLS;
import static com.darvybm.mockupapi.connector.ConnectorField.USERNAME;
import static com.darvybm.mockupapi.connector.ConnectorField.VHOST;

import com.darvybm.mockupapi.model.enums.DestinationFormat;
import com.rabbitmq.client.AMQP;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.ConnectionFactory;
import com.rabbitmq.client.PossibleAuthenticationFailureException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.TimeoutException;
import org.springframework.stereotype.Component;

/**
 * RabbitMQ over AMQP 0-9-1: each event is published to the exchange, routed by the partition key's
 * value (empty without one), and confirmed by the broker.
 */
@Component
public class RabbitDriver implements ConnectorDriver {

  private final Payloads payloads;
  private final Network network;

  public RabbitDriver(Payloads payloads, Network network) {
    this.payloads = payloads;
    this.network = network;
  }

  @Override
  public ConnectorKind.Driver driver() {
    return ConnectorKind.Driver.RABBITMQ;
  }

  @Override
  public String test(ConnectionConfig config, Duration timeout) throws Exception {
    try (com.rabbitmq.client.Connection connection = connect(config, timeout)) {
      return "Connected to RabbitMQ "
          + connection.getServerProperties().getOrDefault("version", "")
          + " at "
          + connection.getAddress().getHostName();
    }
  }

  @Override
  public Sink open(ConnectionConfig config, Duration timeout) throws Exception {
    com.rabbitmq.client.Connection connection = connect(config, timeout);
    Channel channel = connection.createChannel();
    channel.confirmSelect();
    return new Sink() {
      @Override
      public void send(Outgoing outgoing) throws Exception {
        String exchange = outgoing.target().equals("(default)") ? "" : outgoing.target();
        for (Outgoing.Item item : outgoing.items()) {
          String key = outgoing.keyOf(item);
          channel.basicPublish(
              exchange,
              key == null ? "" : key,
              new AMQP.BasicProperties.Builder()
                  .contentType(contentType(outgoing.format()))
                  .deliveryMode(2)
                  .type(item.type())
                  .appId("mockeus")
                  .build(),
              body(item, outgoing.format()));
        }
        channel.waitForConfirmsOrDie(timeout.toMillis());
      }

      @Override
      public void close() {
        try {
          connection.close((int) Duration.ofSeconds(5).toMillis());
        } catch (IOException | RuntimeException e) {
          // Already closed.
        }
      }
    };
  }

  private byte[] body(Outgoing.Item item, DestinationFormat format) {
    return format == DestinationFormat.JSON
        ? item.json().getBytes(StandardCharsets.UTF_8)
        : payloads.message(item.event(), format);
  }

  private static String contentType(DestinationFormat format) {
    return switch (format) {
      case AVRO -> "avro/binary";
      case CSV -> "text/csv";
      default -> "application/json";
    };
  }

  private com.rabbitmq.client.Connection connect(ConnectionConfig config, Duration timeout)
      throws Exception {
    String host = config.required(HOST);
    network.check(host);
    boolean tls = config.flag(TLS);
    ConnectionFactory factory = new ConnectionFactory();
    factory.setHost(host);
    factory.setPort(config.number(PORT, tls ? 5671 : 5672));
    factory.setVirtualHost(config.text(VHOST) == null ? "/" : config.text(VHOST));
    if (config.text(USERNAME) != null) {
      factory.setUsername(config.text(USERNAME));
      factory.setPassword(config.text(PASSWORD) == null ? "" : config.text(PASSWORD));
    }
    factory.setConnectionTimeout((int) timeout.toMillis());
    factory.setHandshakeTimeout((int) timeout.toMillis());
    factory.setAutomaticRecoveryEnabled(false);
    if (tls) {
      factory.useSslProtocol(javax.net.ssl.SSLContext.getDefault());
      factory.enableHostnameVerification();
    }
    try {
      return factory.newConnection("mockeus");
    } catch (PossibleAuthenticationFailureException e) {
      throw new ConnectorException("Authentication failed: the credentials were rejected", e);
    } catch (TimeoutException e) {
      throw new ConnectorException(
          host + " did not answer within " + timeout.toMillis() + " ms", e);
    } catch (java.net.ConnectException e) {
      throw new ConnectorException("Could not reach " + host + ": connection refused", e);
    }
  }
}
