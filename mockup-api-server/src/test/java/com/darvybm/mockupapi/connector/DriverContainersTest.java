package com.darvybm.mockupapi.connector;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.darvybm.mockupapi.config.WebhookProperties;
import com.darvybm.mockupapi.model.enums.DestinationCompression;
import com.darvybm.mockupapi.model.enums.DestinationFormat;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.ConnectionFactory;
import com.rabbitmq.client.GetResponse;
import io.lettuce.core.RedisClient;
import io.lettuce.core.StreamMessage;
import io.lettuce.core.api.StatefulRedisConnection;
import io.nats.client.Nats;
import io.nats.client.Subscription;
import java.nio.charset.StandardCharsets;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.eclipse.paho.client.mqttv3.MqttClient;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.rabbitmq.RabbitMQContainer;
import tools.jackson.databind.json.JsonMapper;

/** Each driver against the real service, in its own container: a test, then two events sent. */
class DriverContainersTest {

  private static final Duration TIMEOUT = Duration.ofSeconds(15);

  static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka-native:4.4.0");
  static final RabbitMQContainer RABBIT = new RabbitMQContainer("rabbitmq:4-alpine");
  static final GenericContainer<?> MQTT =
      new GenericContainer<>("eclipse-mosquitto:2")
          .withCommand("mosquitto", "-c", "/mosquitto-no-auth.conf")
          .withExposedPorts(1883);
  static final GenericContainer<?> REDIS =
      new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);
  static final GenericContainer<?> NATS =
      new GenericContainer<>("nats:2-alpine").withExposedPorts(4222);
  static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18-alpine");

  private final JsonMapper mapper = JsonMapper.builder().build();
  private final Payloads payloads = new Payloads(mapper);
  private final Network network = new Network(new WebhookProperties(true, 20, 64));

  @AfterAll
  static void stop() {
    List.of(KAFKA, RABBIT, MQTT, REDIS, NATS, POSTGRES).forEach(GenericContainer::stop);
  }

  private static ConnectionConfig config(
      ConnectorKind kind, Map<String, Object> settings, Map<String, String> secrets) {
    return new ConnectionConfig(kind, settings, secrets);
  }

  private Outgoing two(String target, DestinationFormat format, String partitionKey) {
    List<Outgoing.Item> items = new ArrayList<>();
    for (int i = 1; i <= 2; i++) {
      Map<String, Object> event = new LinkedHashMap<>();
      event.put("id", i);
      event.put("sensor", "s-" + i);
      event.put("value", 20.5 + i);
      items.add(new Outgoing.Item(event, payloads.json(event), "reading"));
    }
    return new Outgoing(target, items, format, partitionKey, DestinationCompression.NONE);
  }

  @Test
  void kafka() throws Exception {
    KAFKA.start();
    KafkaDriver driver = new KafkaDriver(payloads, network);
    ConnectionConfig config =
        config(
            ConnectorKind.KAFKA,
            Map.of(
                "bootstrapServers", KAFKA.getBootstrapServers(), "securityProtocol", "PLAINTEXT"),
            Map.of());

    assertThat(driver.test(config, TIMEOUT)).isEqualTo("Connected to 1 broker");
    try (ConnectorDriver.Sink sink = driver.open(config, TIMEOUT)) {
      sink.send(two("readings", DestinationFormat.JSON, "sensor"));
    }

    Properties properties = new Properties();
    properties.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers());
    properties.put(ConsumerConfig.GROUP_ID_CONFIG, "check");
    properties.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
    properties.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
    properties.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
    List<ConsumerRecord<String, String>> got = new ArrayList<>();
    try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(properties)) {
      consumer.subscribe(List.of("readings"));
      long until = System.currentTimeMillis() + 20_000;
      while (got.size() < 2 && System.currentTimeMillis() < until) {
        consumer.poll(Duration.ofMillis(500)).forEach(got::add);
      }
    }
    assertThat(got).extracting(ConsumerRecord::key).containsExactlyInAnyOrder("s-1", "s-2");
    assertThat(got).extracting(ConsumerRecord::value).anyMatch(value -> value.contains("\"id\":1"));
  }

  @Test
  void kafkaThatIsNotThere() {
    KafkaDriver driver = new KafkaDriver(payloads, network);
    ConnectionConfig config =
        config(
            ConnectorKind.KAFKA,
            Map.of("bootstrapServers", "127.0.0.1:1", "securityProtocol", "PLAINTEXT"),
            Map.of());

    assertThatThrownBy(() -> driver.test(config, Duration.ofSeconds(3)))
        .isInstanceOf(Exception.class);
  }

  @Test
  void rabbitmq() throws Exception {
    RABBIT.start();
    ConnectionFactory factory = new ConnectionFactory();
    factory.setHost(RABBIT.getHost());
    factory.setPort(RABBIT.getAmqpPort());
    factory.setUsername(RABBIT.getAdminUsername());
    factory.setPassword(RABBIT.getAdminPassword());
    try (com.rabbitmq.client.Connection admin = factory.newConnection();
        Channel channel = admin.createChannel()) {
      channel.exchangeDeclare("events", "fanout");
      channel.queueDeclare("check", true, false, false, null);
      channel.queueBind("check", "events", "");

      RabbitDriver driver = new RabbitDriver(payloads, network);
      ConnectionConfig config =
          config(
              ConnectorKind.RABBITMQ,
              Map.of(
                  "host", RABBIT.getHost(),
                  "port", RABBIT.getAmqpPort(),
                  "username", RABBIT.getAdminUsername(),
                  "tls", false),
              Map.of("password", RABBIT.getAdminPassword()));
      assertThat(driver.test(config, TIMEOUT)).startsWith("Connected to RabbitMQ");
      try (ConnectorDriver.Sink sink = driver.open(config, TIMEOUT)) {
        sink.send(two("events", DestinationFormat.CSV, null));
      }
      GetResponse first = channel.basicGet("check", true);
      assertThat(first.getProps().getContentType()).isEqualTo("text/csv");
      assertThat(new String(first.getBody(), StandardCharsets.UTF_8))
          .isEqualTo("id,sensor,value\r\n1,s-1,21.5\r\n");
      assertThat(channel.basicGet("check", true)).isNotNull();

      ConnectionConfig wrong =
          config(
              ConnectorKind.RABBITMQ,
              Map.of(
                  "host",
                  RABBIT.getHost(),
                  "port",
                  RABBIT.getAmqpPort(),
                  "username",
                  "nobody",
                  "tls",
                  false),
              Map.of("password", "wrong"));
      assertThatThrownBy(() -> driver.test(wrong, TIMEOUT)).hasMessageContaining("Authentication");
    }
  }

  @Test
  void mqtt() throws Exception {
    MQTT.start();
    String url = "tcp://" + MQTT.getHost() + ":" + MQTT.getMappedPort(1883);
    BlockingQueue<String> got = new LinkedBlockingQueue<>();
    MqttClient listener = new MqttClient(url, "check", new MemoryPersistence());
    listener.connect();
    listener.subscribe(
        "sensors/readings", 1, (topic, message) -> got.add(new String(message.getPayload())));

    MqttDriver driver = new MqttDriver(network);
    ConnectionConfig config = config(ConnectorKind.MQTT, Map.of("url", url), Map.of());
    assertThat(driver.test(config, TIMEOUT)).isEqualTo("Connected to " + url);
    try (ConnectorDriver.Sink sink = driver.open(config, TIMEOUT)) {
      sink.send(two("sensors/readings", DestinationFormat.JSON, null));
    }

    assertThat(got.poll(10, TimeUnit.SECONDS)).contains("\"sensor\":\"s-1\"");
    assertThat(got.poll(10, TimeUnit.SECONDS)).contains("\"sensor\":\"s-2\"");
    listener.disconnect();
    listener.close();
  }

  @Test
  void redis() throws Exception {
    REDIS.start();
    RedisDriver driver = new RedisDriver(network);
    ConnectionConfig config =
        config(
            ConnectorKind.REDIS,
            Map.of("host", REDIS.getHost(), "port", REDIS.getMappedPort(6379), "tls", false),
            Map.of());

    assertThat(driver.test(config, TIMEOUT)).startsWith("Connected to Redis");
    try (ConnectorDriver.Sink sink = driver.open(config, TIMEOUT)) {
      sink.send(two("readings", DestinationFormat.JSON, "sensor"));
    }

    RedisClient client =
        RedisClient.create("redis://" + REDIS.getHost() + ":" + REDIS.getMappedPort(6379));
    try (StatefulRedisConnection<String, String> connection = client.connect()) {
      List<StreamMessage<String, String>> messages =
          connection.sync().xrange("readings", io.lettuce.core.Range.create("-", "+"));
      assertThat(messages).hasSize(2);
      assertThat(messages.getFirst().getBody())
          .containsEntry("type", "reading")
          .containsEntry("key", "s-1");
      assertThat(mapper.readTree(messages.getFirst().getBody().get("data")).get("id").asInt())
          .isEqualTo(1);
    } finally {
      client.shutdown();
    }
  }

  @Test
  void nats() throws Exception {
    NATS.start();
    String url = "nats://" + NATS.getHost() + ":" + NATS.getMappedPort(4222);
    try (io.nats.client.Connection listener = Nats.connect(url)) {
      Subscription subscription = listener.subscribe("sensors.readings");
      listener.flush(TIMEOUT);

      NatsDriver driver = new NatsDriver(payloads, network);
      ConnectionConfig config = config(ConnectorKind.NATS, Map.of("url", url), Map.of());
      assertThat(driver.test(config, TIMEOUT)).startsWith("Connected to NATS");
      try (ConnectorDriver.Sink sink = driver.open(config, TIMEOUT)) {
        sink.send(two("sensors.readings", DestinationFormat.JSON, null));
      }

      assertThat(new String(subscription.nextMessage(TIMEOUT).getData()))
          .contains("\"sensor\":\"s-1\"");
      assertThat(subscription.nextMessage(TIMEOUT)).isNotNull();
    }
  }

  @Test
  void postgresql() throws Exception {
    POSTGRES.start();
    SqlDriver driver = new SqlDriver(payloads, network);
    ConnectionConfig config =
        config(
            ConnectorKind.POSTGRESQL,
            Map.of(
                "host", POSTGRES.getHost(),
                "port", POSTGRES.getMappedPort(5432),
                "database", POSTGRES.getDatabaseName(),
                "username", POSTGRES.getUsername(),
                "tls", false),
            Map.of("password", POSTGRES.getPassword()));

    assertThat(driver.test(config, TIMEOUT)).startsWith("Connected to PostgreSQL");
    try (var admin =
            DriverManager.getConnection(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        var statement = admin.createStatement()) {
      statement.execute("CREATE TABLE readings (id INT, sensor TEXT, value NUMERIC)");

      try (ConnectorDriver.Sink sink = driver.open(config, TIMEOUT)) {
        // A table that is not there is made; one that is takes the fields it has columns for.
        sink.send(two("events_out", DestinationFormat.JSON, null));
        sink.send(two("readings", DestinationFormat.JSON, null));
      }

      try (ResultSet rows =
          statement.executeQuery("SELECT event->>'sensor' FROM events_out ORDER BY received_at")) {
        assertThat(rows.next()).isTrue();
        assertThat(rows.getString(1)).isEqualTo("s-1");
      }
      try (ResultSet rows =
          statement.executeQuery("SELECT id, sensor, value FROM readings ORDER BY id")) {
        assertThat(rows.next()).isTrue();
        assertThat(rows.getInt(1)).isEqualTo(1);
        assertThat(rows.getString(2)).isEqualTo("s-1");
        assertThat(rows.getDouble(3)).isEqualTo(21.5);
        assertThat(rows.next()).isTrue();
      }
    }

    ConnectionConfig wrong =
        config(
            ConnectorKind.POSTGRESQL,
            Map.of(
                "host", POSTGRES.getHost(),
                "port", POSTGRES.getMappedPort(5432),
                "database", POSTGRES.getDatabaseName(),
                "username", POSTGRES.getUsername(),
                "tls", false),
            Map.of("password", "wrong"));
    assertThatThrownBy(() -> driver.test(wrong, TIMEOUT)).hasMessageContaining("Authentication");
  }
}
