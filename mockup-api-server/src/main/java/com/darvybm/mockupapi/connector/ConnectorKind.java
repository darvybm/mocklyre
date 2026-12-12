package com.darvybm.mockupapi.connector;

import static com.darvybm.mockupapi.connector.ConnectorField.API_KEY;
import static com.darvybm.mockupapi.connector.ConnectorField.API_SECRET;
import static com.darvybm.mockupapi.connector.ConnectorField.APP_ID;
import static com.darvybm.mockupapi.connector.ConnectorField.BOOTSTRAP_SERVERS;
import static com.darvybm.mockupapi.connector.ConnectorField.BOT_TOKEN;
import static com.darvybm.mockupapi.connector.ConnectorField.BUCKET;
import static com.darvybm.mockupapi.connector.ConnectorField.CHAT_ID;
import static com.darvybm.mockupapi.connector.ConnectorField.CLUSTER;
import static com.darvybm.mockupapi.connector.ConnectorField.DATABASE;
import static com.darvybm.mockupapi.connector.ConnectorField.DATA_REGION;
import static com.darvybm.mockupapi.connector.ConnectorField.HOST;
import static com.darvybm.mockupapi.connector.ConnectorField.ORGANIZATION;
import static com.darvybm.mockupapi.connector.ConnectorField.PASSWORD;
import static com.darvybm.mockupapi.connector.ConnectorField.PORT;
import static com.darvybm.mockupapi.connector.ConnectorField.SASL_MECHANISM;
import static com.darvybm.mockupapi.connector.ConnectorField.SECURITY_PROTOCOL;
import static com.darvybm.mockupapi.connector.ConnectorField.SITE;
import static com.darvybm.mockupapi.connector.ConnectorField.TLS;
import static com.darvybm.mockupapi.connector.ConnectorField.TOKEN;
import static com.darvybm.mockupapi.connector.ConnectorField.URL;
import static com.darvybm.mockupapi.connector.ConnectorField.USERNAME;
import static com.darvybm.mockupapi.connector.ConnectorField.VHOST;
import static com.darvybm.mockupapi.connector.ConnectorField.WEBHOOK_URL;
import static com.darvybm.mockupapi.model.enums.DestinationCompression.GZIP;
import static com.darvybm.mockupapi.model.enums.DestinationCompression.NONE;
import static com.darvybm.mockupapi.model.enums.DestinationCompression.ZSTD;
import static com.darvybm.mockupapi.model.enums.DestinationFormat.AVRO;
import static com.darvybm.mockupapi.model.enums.DestinationFormat.CSV;
import static com.darvybm.mockupapi.model.enums.DestinationFormat.JSON;
import static com.darvybm.mockupapi.model.enums.DestinationFormat.NDJSON;

import com.darvybm.mockupapi.model.enums.DestinationCompression;
import com.darvybm.mockupapi.model.enums.DestinationFormat;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Every service a connection can reach, as the app's catalog lists it: the fields it asks for, the
 * formats a destination may write, and whether it sends in groups. The app draws its screens from
 * its own copy; the two must list the same services and fields.
 */
public enum ConnectorKind {
  KAFKA(Driver.KAFKA, kafkaFields(), Set.of(JSON, AVRO, CSV), false),
  CONFLUENT(
      Driver.KAFKA,
      List.of(BOOTSTRAP_SERVERS, API_KEY, API_SECRET),
      Set.of(JSON, AVRO, CSV),
      false),
  REDPANDA(Driver.KAFKA, kafkaFields(), Set.of(JSON, AVRO, CSV), false),
  RABBITMQ(
      Driver.RABBITMQ,
      List.of(HOST, PORT, VHOST, USERNAME, PASSWORD, TLS),
      Set.of(JSON, AVRO, CSV),
      false),
  NATS(Driver.NATS, List.of(URL, TOKEN), Set.of(JSON, AVRO), false),
  REDIS(Driver.REDIS, List.of(HOST, PORT, PASSWORD, TLS), Set.of(JSON), false),
  MQTT(Driver.MQTT, List.of(URL, USERNAME, PASSWORD), Set.of(JSON), false),
  TINYBIRD(Driver.HTTP, List.of(URL, TOKEN), Set.of(NDJSON), true),
  CLICKHOUSE(Driver.HTTP, List.of(URL, DATABASE, USERNAME, PASSWORD), Set.of(NDJSON, CSV), true),
  INFLUXDB(Driver.HTTP, List.of(URL, ORGANIZATION, BUCKET, TOKEN), Set.of(JSON), true),
  TIMESCALE(Driver.SQL, sqlFields(), Set.of(JSON), true),
  ELASTICSEARCH(Driver.HTTP, List.of(URL, API_KEY), Set.of(JSON), true),
  OPENSEARCH(Driver.HTTP, List.of(URL, USERNAME, PASSWORD), Set.of(JSON), true),
  MIXPANEL(Driver.HTTP, List.of(TOKEN), Set.of(JSON), true),
  POSTHOG(Driver.HTTP, List.of(URL, API_KEY), Set.of(JSON), true),
  DATADOG(Driver.HTTP, List.of(SITE, API_KEY), Set.of(JSON), true),
  SPLUNK(Driver.HTTP, List.of(URL, TOKEN), Set.of(JSON), true),
  NEW_RELIC(Driver.HTTP, List.of(DATA_REGION, API_KEY), Set.of(JSON), true),
  LOKI(Driver.HTTP, List.of(URL, USERNAME, PASSWORD), Set.of(JSON), true),
  ABLY(Driver.HTTP, List.of(API_KEY), Set.of(JSON), false),
  PUSHER(Driver.HTTP, List.of(APP_ID, API_KEY, API_SECRET, CLUSTER), Set.of(JSON), false),
  SUPABASE(Driver.HTTP, List.of(URL, API_KEY), Set.of(JSON), false),
  POSTGRESQL(Driver.SQL, sqlFields(), Set.of(JSON), true),
  MYSQL(Driver.SQL, sqlFields(), Set.of(JSON), true),
  COCKROACHDB(Driver.SQL, sqlFields(), Set.of(JSON), true),
  SLACK(Driver.HTTP, List.of(WEBHOOK_URL), Set.of(JSON), false),
  DISCORD(Driver.HTTP, List.of(WEBHOOK_URL), Set.of(JSON), false),
  TELEGRAM(Driver.HTTP, List.of(BOT_TOKEN, CHAT_ID), Set.of(JSON), false),
  HTTP(Driver.HTTP, List.of(URL, TOKEN), Set.of(JSON, NDJSON), true),
  ZAPIER(Driver.HTTP, List.of(WEBHOOK_URL), Set.of(JSON), false),
  N8N(Driver.HTTP, List.of(WEBHOOK_URL), Set.of(JSON), false),
  MAKE(Driver.HTTP, List.of(WEBHOOK_URL), Set.of(JSON), false);

  /** How the server talks to the service. */
  public enum Driver {
    HTTP,
    KAFKA,
    RABBITMQ,
    NATS,
    REDIS,
    MQTT,
    SQL
  }

  private final Driver driver;
  private final List<ConnectorField> fields;
  private final Set<DestinationFormat> formats;
  private final boolean batched;

  ConnectorKind(
      Driver driver, List<ConnectorField> fields, Set<DestinationFormat> formats, boolean batched) {
    this.driver = driver;
    this.fields = fields;
    this.formats = formats;
    this.batched = batched;
  }

  public static Optional<ConnectorKind> of(String name) {
    return Arrays.stream(values()).filter(kind -> kind.name().equals(name)).findFirst();
  }

  public Driver driver() {
    return driver;
  }

  public List<ConnectorField> fields() {
    return fields;
  }

  public Set<DestinationFormat> formats() {
    return formats;
  }

  /** Whether it sends events in groups; the others send them one by one, uncompressed. */
  public boolean batched() {
    return batched;
  }

  /**
   * The compressions its destinations may ask for. One by one nothing is compressed; over HTTP the
   * services take gzip, ClickHouse and plain HTTP receivers also zstd; a database takes rows, never
   * compressed.
   */
  public Set<DestinationCompression> compressions() {
    if (!batched || driver == Driver.SQL) {
      return Set.of(NONE);
    }
    if (this == CLICKHOUSE || this == HTTP) {
      return Set.of(NONE, GZIP, ZSTD);
    }
    return Set.of(NONE, GZIP);
  }

  private static List<ConnectorField> kafkaFields() {
    return List.of(BOOTSTRAP_SERVERS, SECURITY_PROTOCOL, SASL_MECHANISM, USERNAME, PASSWORD);
  }

  private static List<ConnectorField> sqlFields() {
    return List.of(HOST, PORT, DATABASE, USERNAME, PASSWORD, TLS);
  }
}
