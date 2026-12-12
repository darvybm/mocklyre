package com.darvybm.mockupapi.connector;

import static com.darvybm.mockupapi.connector.ConnectorField.API_KEY;
import static com.darvybm.mockupapi.connector.ConnectorField.API_SECRET;
import static com.darvybm.mockupapi.connector.ConnectorField.BOOTSTRAP_SERVERS;
import static com.darvybm.mockupapi.connector.ConnectorField.PASSWORD;
import static com.darvybm.mockupapi.connector.ConnectorField.SASL_MECHANISM;
import static com.darvybm.mockupapi.connector.ConnectorField.SECURITY_PROTOCOL;
import static com.darvybm.mockupapi.connector.ConnectorField.USERNAME;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.apache.kafka.clients.CommonClientConfigs;
import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.apache.kafka.clients.admin.DescribeClusterResult;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.clients.producer.RecordMetadata;
import org.apache.kafka.common.config.SaslConfigs;
import org.apache.kafka.common.errors.AuthenticationException;
import org.apache.kafka.common.errors.AuthorizationException;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.springframework.stereotype.Component;

/** Kafka, Confluent Cloud and Redpanda, through the Kafka protocol. */
@Component
public class KafkaDriver implements ConnectorDriver {

  private final Payloads payloads;
  private final Network network;

  public KafkaDriver(Payloads payloads, Network network) {
    this.payloads = payloads;
    this.network = network;
  }

  @Override
  public ConnectorKind.Driver driver() {
    return ConnectorKind.Driver.KAFKA;
  }

  @Override
  public String test(ConnectionConfig config, Duration timeout) throws Exception {
    Properties properties = properties(config, timeout);
    try (Admin admin = Admin.create(properties)) {
      DescribeClusterResult cluster = admin.describeCluster();
      int brokers = cluster.nodes().get(timeout.toMillis(), TimeUnit.MILLISECONDS).size();
      return "Connected to " + brokers + (brokers == 1 ? " broker" : " brokers");
    } catch (ExecutionException e) {
      throw translated(e.getCause());
    } catch (TimeoutException e) {
      throw new ConnectorException(
          "No broker answered within " + timeout.toMillis() + " ms at " + servers(config), e);
    }
  }

  @Override
  public Sink open(ConnectionConfig config, Duration timeout) {
    Properties properties = properties(config, timeout);
    properties.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, ByteArraySerializer.class);
    properties.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, ByteArraySerializer.class);
    properties.put(ProducerConfig.ACKS_CONFIG, "all");
    properties.put(ProducerConfig.MAX_BLOCK_MS_CONFIG, (int) timeout.toMillis());
    properties.put(ProducerConfig.DELIVERY_TIMEOUT_MS_CONFIG, (int) timeout.toMillis() * 3);
    properties.put(ProducerConfig.REQUEST_TIMEOUT_MS_CONFIG, (int) timeout.toMillis());
    properties.put(ProducerConfig.LINGER_MS_CONFIG, 5);
    KafkaProducer<byte[], byte[]> producer = new KafkaProducer<>(properties);
    return new Sink() {
      @Override
      public void send(Outgoing outgoing) throws Exception {
        List<Future<RecordMetadata>> sent = new ArrayList<>(outgoing.items().size());
        for (Outgoing.Item item : outgoing.items()) {
          String key = outgoing.keyOf(item);
          sent.add(
              producer.send(
                  new ProducerRecord<>(
                      outgoing.target(),
                      key == null ? null : key.getBytes(StandardCharsets.UTF_8),
                      value(item, outgoing))));
        }
        producer.flush();
        try {
          for (Future<RecordMetadata> each : sent) {
            each.get(timeout.toMillis() * 3, TimeUnit.MILLISECONDS);
          }
        } catch (ExecutionException e) {
          throw translated(e.getCause());
        }
      }

      @Override
      public void close() {
        producer.close(Duration.ofSeconds(5));
      }
    };
  }

  /** The message: the event as the format asks, or its chaos-touched JSON as it is. */
  private byte[] value(Outgoing.Item item, Outgoing outgoing) {
    return switch (outgoing.format()) {
      case AVRO, CSV -> payloads.message(item.event(), outgoing.format());
      default -> item.json().getBytes(StandardCharsets.UTF_8);
    };
  }

  private Properties properties(ConnectionConfig config, Duration timeout) {
    String servers = servers(config);
    network.checkHosts(servers);
    Properties properties = new Properties();
    properties.put(CommonClientConfigs.BOOTSTRAP_SERVERS_CONFIG, servers);
    properties.put(CommonClientConfigs.CLIENT_ID_CONFIG, "mockeus");
    properties.put(AdminClientConfig.REQUEST_TIMEOUT_MS_CONFIG, (int) timeout.toMillis());
    properties.put(AdminClientConfig.DEFAULT_API_TIMEOUT_MS_CONFIG, (int) timeout.toMillis());
    properties.put(CommonClientConfigs.SOCKET_CONNECTION_SETUP_TIMEOUT_MS_CONFIG, 5_000L);
    properties.put(CommonClientConfigs.SOCKET_CONNECTION_SETUP_TIMEOUT_MAX_MS_CONFIG, 10_000L);
    properties.put(CommonClientConfigs.RECONNECT_BACKOFF_MAX_MS_CONFIG, 2_000L);
    String protocol;
    String mechanism;
    String user;
    String password;
    if (config.kind() == ConnectorKind.CONFLUENT) {
      protocol = "SASL_SSL";
      mechanism = "PLAIN";
      user = config.required(API_KEY);
      password = config.text(API_SECRET);
    } else {
      protocol = config.required(SECURITY_PROTOCOL);
      mechanism = config.required(SASL_MECHANISM);
      user = config.text(USERNAME);
      password = config.text(PASSWORD);
    }
    properties.put(CommonClientConfigs.SECURITY_PROTOCOL_CONFIG, protocol);
    if (protocol.startsWith("SASL")) {
      if (user == null) {
        throw new ConnectorException("SASL needs a username");
      }
      properties.put(SaslConfigs.SASL_MECHANISM, mechanism);
      String module =
          mechanism.startsWith("SCRAM")
              ? "org.apache.kafka.common.security.scram.ScramLoginModule"
              : "org.apache.kafka.common.security.plain.PlainLoginModule";
      properties.put(
          SaslConfigs.SASL_JAAS_CONFIG,
          module
              + " required username=\""
              + jaas(user)
              + "\" password=\""
              + jaas(password == null ? "" : password)
              + "\";");
    }
    return properties;
  }

  private static String servers(ConnectionConfig config) {
    return config.required(BOOTSTRAP_SERVERS).replace(" ", "");
  }

  private static String jaas(String value) {
    return value.replace("\\", "\\\\").replace("\"", "\\\"");
  }

  private static Exception translated(Throwable cause) {
    if (cause instanceof AuthenticationException || cause instanceof AuthorizationException) {
      return new ConnectorException(
          "Authentication failed: " + ConnectorException.describe(cause), cause);
    }
    return cause instanceof Exception exception
        ? exception
        : new ConnectorException(ConnectorException.describe(cause), cause);
  }
}
