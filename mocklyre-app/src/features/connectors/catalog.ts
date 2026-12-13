/**
 * Every service a project can connect to, described as data: its category, logo, the fields its
 * connection asks for and what a destination writes to. The screens are built from this list, so
 * adding a service means adding an entry here (and its words in the translations).
 */

export type ConnectorCategory =
  "queues" | "analytics" | "observability" | "realtime" | "databases" | "messaging" | "generic";

export const CATEGORIES: readonly ConnectorCategory[] = [
  "queues",
  "analytics",
  "observability",
  "realtime",
  "databases",
  "messaging",
  "generic",
];

export type FieldKey =
  | "bootstrapServers"
  | "securityProtocol"
  | "saslMechanism"
  | "username"
  | "password"
  | "apiKey"
  | "apiSecret"
  | "url"
  | "host"
  | "port"
  | "database"
  | "vhost"
  | "tls"
  | "token"
  | "appId"
  | "cluster"
  | "site"
  | "webhookUrl"
  | "botToken"
  | "chatId"
  | "organization"
  | "bucket"
  | "dataRegion";

export interface FieldSpec {
  type: "text" | "password" | "number" | "select" | "switch" | "textarea";
  /** Secret values are written but never shown again or exported. */
  secret?: boolean;
  required?: boolean;
  placeholder?: string;
  options?: readonly string[];
  defaultValue?: string | number | boolean;
}

/** The fields every service draws from: the same label and control wherever they appear. */
export const FIELDS: Record<FieldKey, FieldSpec> = {
  bootstrapServers: { type: "text", required: true, placeholder: "broker1:9092,broker2:9092" },
  securityProtocol: {
    type: "select",
    options: ["PLAINTEXT", "SSL", "SASL_PLAINTEXT", "SASL_SSL"],
    defaultValue: "SASL_SSL",
  },
  saslMechanism: {
    type: "select",
    options: ["PLAIN", "SCRAM-SHA-256", "SCRAM-SHA-512"],
    defaultValue: "PLAIN",
  },
  username: { type: "text" },
  password: { type: "password", secret: true },
  apiKey: { type: "password", secret: true, required: true },
  apiSecret: { type: "password", secret: true },
  url: { type: "text", required: true, placeholder: "https://" },
  host: { type: "text", required: true, placeholder: "localhost" },
  port: { type: "number" },
  database: { type: "text", required: true },
  vhost: { type: "text", placeholder: "/", defaultValue: "/" },
  tls: { type: "switch", defaultValue: true },
  token: { type: "password", secret: true, required: true },
  appId: { type: "text", required: true },
  cluster: { type: "text", required: true, placeholder: "us2" },
  site: {
    type: "select",
    options: ["datadoghq.com", "us3.datadoghq.com", "us5.datadoghq.com", "datadoghq.eu"],
    defaultValue: "datadoghq.com",
  },
  webhookUrl: { type: "password", secret: true, required: true, placeholder: "https://" },
  botToken: { type: "password", secret: true, required: true },
  chatId: { type: "text", required: true },
  organization: { type: "text", required: true },
  bucket: { type: "text", required: true },
  dataRegion: { type: "select", options: ["US", "EU"], defaultValue: "US" },
};

/** What a destination of the service writes to, named as the service names it. */
export type TargetKind =
  | "topic"
  | "stream"
  | "exchange"
  | "subject"
  | "channel"
  | "table"
  | "index"
  | "dataSource"
  | "measurement"
  | "path"
  | "event";

export type Format = "JSON" | "NDJSON" | "CSV" | "AVRO" | "PARQUET";

export interface Connector {
  kind: string;
  /** The service's own name, not translated. */
  name: string;
  category: ConnectorCategory;
  /** Simple Icons slug, or null for the category icon. */
  logo: string | null;
  /** Brand color for the logo on hover. */
  color?: string;
  fields: readonly FieldKey[];
  target: TargetKind;
  targetPlaceholder: string;
  formats: readonly Format[];
  /** Whether events can be grouped by a field's value (Kafka message keys, for example). */
  partitioned?: boolean;
  /** Whether it sends events in groups instead of one by one. */
  batched?: boolean;
}

const KAFKA_FIELDS: readonly FieldKey[] = [
  "bootstrapServers",
  "securityProtocol",
  "saslMechanism",
  "username",
  "password",
];
const SQL_FIELDS: readonly FieldKey[] = ["host", "port", "database", "username", "password", "tls"];
const QUEUE_FORMATS: readonly Format[] = ["JSON", "AVRO", "CSV"];

export const CONNECTORS: readonly Connector[] = [
  // Queues and messaging
  {
    kind: "KAFKA",
    name: "Apache Kafka",
    category: "queues",
    logo: "apachekafka",
    fields: KAFKA_FIELDS,
    target: "topic",
    targetPlaceholder: "lecturas",
    formats: QUEUE_FORMATS,
    partitioned: true,
  },
  {
    kind: "CONFLUENT",
    name: "Confluent Cloud",
    category: "queues",
    logo: "apachekafka",
    fields: ["bootstrapServers", "apiKey", "apiSecret"],
    target: "topic",
    targetPlaceholder: "lecturas",
    formats: QUEUE_FORMATS,
    partitioned: true,
  },
  {
    kind: "REDPANDA",
    name: "Redpanda",
    category: "queues",
    logo: null,
    color: "#E2401B",
    fields: KAFKA_FIELDS,
    target: "topic",
    targetPlaceholder: "lecturas",
    formats: QUEUE_FORMATS,
    partitioned: true,
  },
  {
    kind: "RABBITMQ",
    name: "RabbitMQ",
    category: "queues",
    logo: "rabbitmq",
    color: "#FF6600",
    fields: ["host", "port", "vhost", "username", "password", "tls"],
    target: "exchange",
    targetPlaceholder: "eventos",
    formats: QUEUE_FORMATS,
  },
  {
    kind: "NATS",
    name: "NATS",
    category: "queues",
    logo: "natsdotio",
    color: "#27AAE1",
    fields: ["url", "token"],
    target: "subject",
    targetPlaceholder: "sensores.lecturas",
    formats: ["JSON", "AVRO"],
  },
  {
    kind: "REDIS",
    name: "Redis Streams",
    category: "queues",
    logo: "redis",
    color: "#FF4438",
    fields: ["host", "port", "password", "tls"],
    target: "stream",
    targetPlaceholder: "lecturas",
    formats: ["JSON"],
  },
  {
    kind: "MQTT",
    name: "Broker MQTT",
    category: "queues",
    logo: "mqtt",
    color: "#660066",
    fields: ["url", "username", "password"],
    target: "topic",
    targetPlaceholder: "casa/salon/temperatura",
    formats: ["JSON"],
  },
  // Analytics and time series
  {
    kind: "TINYBIRD",
    name: "Tinybird",
    category: "analytics",
    logo: null,
    color: "#27F795",
    fields: ["url", "token"],
    target: "dataSource",
    targetPlaceholder: "lecturas",
    formats: ["NDJSON"],
    batched: true,
  },
  {
    kind: "CLICKHOUSE",
    name: "ClickHouse",
    category: "analytics",
    logo: "clickhouse",
    color: "#FFCC01",
    fields: ["url", "database", "username", "password"],
    target: "table",
    targetPlaceholder: "lecturas",
    formats: ["NDJSON", "CSV"],
    batched: true,
  },
  {
    kind: "INFLUXDB",
    name: "InfluxDB",
    category: "analytics",
    logo: "influxdb",
    color: "#22ADF6",
    fields: ["url", "organization", "bucket", "token"],
    target: "measurement",
    targetPlaceholder: "temperatura",
    formats: ["JSON"],
    batched: true,
  },
  {
    kind: "TIMESCALE",
    name: "TimescaleDB",
    category: "analytics",
    logo: "timescale",
    color: "#FDB515",
    fields: SQL_FIELDS,
    target: "table",
    targetPlaceholder: "lecturas",
    formats: ["JSON"],
    batched: true,
  },
  {
    kind: "ELASTICSEARCH",
    name: "Elasticsearch",
    category: "analytics",
    logo: "elasticsearch",
    color: "#005571",
    fields: ["url", "apiKey"],
    target: "index",
    targetPlaceholder: "lecturas",
    formats: ["JSON"],
    batched: true,
  },
  {
    kind: "OPENSEARCH",
    name: "OpenSearch",
    category: "analytics",
    logo: "opensearch",
    color: "#005EB8",
    fields: ["url", "username", "password"],
    target: "index",
    targetPlaceholder: "lecturas",
    formats: ["JSON"],
    batched: true,
  },
  {
    kind: "MIXPANEL",
    name: "Mixpanel",
    category: "analytics",
    logo: "mixpanel",
    color: "#7856FF",
    fields: ["token"],
    target: "event",
    targetPlaceholder: "Lectura recibida",
    formats: ["JSON"],
    batched: true,
  },
  {
    kind: "POSTHOG",
    name: "PostHog",
    category: "analytics",
    logo: "posthog",
    color: "#F54E00",
    fields: ["url", "apiKey"],
    target: "event",
    targetPlaceholder: "lectura_recibida",
    formats: ["JSON"],
    batched: true,
  },
  // Observability
  {
    kind: "DATADOG",
    name: "Datadog",
    category: "observability",
    logo: "datadog",
    color: "#632CA6",
    fields: ["site", "apiKey"],
    target: "path",
    targetPlaceholder: "service:sensores",
    formats: ["JSON"],
    batched: true,
  },
  {
    kind: "SPLUNK",
    name: "Splunk HEC",
    category: "observability",
    logo: "splunk",
    fields: ["url", "token"],
    target: "index",
    targetPlaceholder: "main",
    formats: ["JSON"],
    batched: true,
  },
  {
    kind: "NEW_RELIC",
    name: "New Relic",
    category: "observability",
    logo: "newrelic",
    color: "#1CE783",
    fields: ["dataRegion", "apiKey"],
    target: "event",
    targetPlaceholder: "Lectura",
    formats: ["JSON"],
    batched: true,
  },
  {
    kind: "LOKI",
    name: "Grafana Loki",
    category: "observability",
    logo: "grafana",
    color: "#F46800",
    fields: ["url", "username", "password"],
    target: "stream",
    targetPlaceholder: '{app="sensores"}',
    formats: ["JSON"],
    batched: true,
  },
  // Realtime
  {
    kind: "ABLY",
    name: "Ably",
    category: "realtime",
    logo: null,
    color: "#FF5416",
    fields: ["apiKey"],
    target: "channel",
    targetPlaceholder: "lecturas",
    formats: ["JSON"],
  },
  {
    kind: "PUSHER",
    name: "Pusher Channels",
    category: "realtime",
    logo: "pusher",
    color: "#300D4F",
    fields: ["appId", "apiKey", "apiSecret", "cluster"],
    target: "channel",
    targetPlaceholder: "lecturas",
    formats: ["JSON"],
  },
  {
    kind: "SUPABASE",
    name: "Supabase Realtime",
    category: "realtime",
    logo: "supabase",
    color: "#3FCF8E",
    fields: ["url", "apiKey"],
    target: "channel",
    targetPlaceholder: "lecturas",
    formats: ["JSON"],
  },
  // Databases
  {
    kind: "POSTGRESQL",
    name: "PostgreSQL",
    category: "databases",
    logo: "postgresql",
    color: "#4169E1",
    fields: SQL_FIELDS,
    target: "table",
    targetPlaceholder: "lecturas",
    formats: ["JSON"],
    batched: true,
  },
  {
    kind: "MYSQL",
    name: "MySQL",
    category: "databases",
    logo: "mysql",
    color: "#4479A1",
    fields: SQL_FIELDS,
    target: "table",
    targetPlaceholder: "lecturas",
    formats: ["JSON"],
    batched: true,
  },
  {
    kind: "COCKROACHDB",
    name: "CockroachDB",
    category: "databases",
    logo: "cockroachlabs",
    color: "#6933FF",
    fields: SQL_FIELDS,
    target: "table",
    targetPlaceholder: "lecturas",
    formats: ["JSON"],
    batched: true,
  },
  // Chat and alerts
  {
    kind: "SLACK",
    name: "Slack",
    category: "messaging",
    logo: "slack",
    color: "#4A154B",
    fields: ["webhookUrl"],
    target: "channel",
    targetPlaceholder: "#alertas",
    formats: ["JSON"],
  },
  {
    kind: "DISCORD",
    name: "Discord",
    category: "messaging",
    logo: "discord",
    color: "#5865F2",
    fields: ["webhookUrl"],
    target: "channel",
    targetPlaceholder: "alertas",
    formats: ["JSON"],
  },
  {
    kind: "TELEGRAM",
    name: "Telegram",
    category: "messaging",
    logo: "telegram",
    color: "#26A5E4",
    fields: ["botToken", "chatId"],
    target: "channel",
    targetPlaceholder: "@alertas",
    formats: ["JSON"],
  },
  // Generic and automation
  {
    kind: "HTTP",
    name: "HTTP",
    category: "generic",
    logo: null,
    fields: ["url", "token"],
    target: "path",
    targetPlaceholder: "/eventos",
    formats: ["JSON", "NDJSON"],
    batched: true,
  },
  {
    kind: "ZAPIER",
    name: "Zapier",
    category: "generic",
    logo: "zapier",
    color: "#FF4F00",
    fields: ["webhookUrl"],
    target: "event",
    targetPlaceholder: "lectura",
    formats: ["JSON"],
  },
  {
    kind: "N8N",
    name: "n8n",
    category: "generic",
    logo: "n8n",
    color: "#EA4B71",
    fields: ["webhookUrl"],
    target: "event",
    targetPlaceholder: "lectura",
    formats: ["JSON"],
  },
  {
    kind: "MAKE",
    name: "Make",
    category: "generic",
    logo: "make",
    color: "#6D00CC",
    fields: ["webhookUrl"],
    target: "event",
    targetPlaceholder: "lectura",
    formats: ["JSON"],
  },
];

/**
 * The services the app offers: those whose driver passes automated tests against the real
 * service in Docker (see docs/connectors/README.md). The others stay in the catalog above, so it
 * still matches the server's, but are hidden until they are tested too.
 */
const TESTED = new Set(["HTTP", "KAFKA", "RABBITMQ", "NATS", "REDIS", "MQTT", "POSTGRESQL"]);

export const AVAILABLE_CONNECTORS = CONNECTORS.filter((connector) => TESTED.has(connector.kind));

/** The categories that have at least one service on offer. */
export const AVAILABLE_CATEGORIES = CATEGORIES.filter((category) =>
  AVAILABLE_CONNECTORS.some((connector) => connector.category === category),
);

const BY_KIND = new Map(CONNECTORS.map((connector) => [connector.kind, connector]));

export const connectorOf = (kind: string) => BY_KIND.get(kind);
