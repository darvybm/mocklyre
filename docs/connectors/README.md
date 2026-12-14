# Connector verification

No connector ships to production until it has passed every check on this page against the real
service. The drivers follow each service's documented API and official client libraries, but
following the documentation is not the same as working: paths, headers, signatures and body formats
only count as correct once a real service has accepted them.

This page lists what has been verified, what is left, and how to verify each connector by hand.

- [Status](#status)
- [What "verified" means](#what-verified-means)
- [Before you start](#before-you-start)
- [Tutorial: verify one connector](#tutorial-verify-one-connector)
- [Per connector](#per-connector)
- [Automated tests](#automated-tests)
- [Known gaps](#known-gaps)

## Status

Levels, from weakest to strongest:

- **Written**: the driver exists; nothing has run it.
- **Request shape**: an automated test checks the exact request (path, headers, body) against a local
  receiver. It proves the request is the one we meant to send, not that the service accepts it.
- **Container**: an automated test sends real events to the service running in Docker and reads them
  back.
- **Verified**: the full [checklist](#what-verified-means) passed by hand, through the app, against
  the real service. Only this level allows production.

| Connector | Driver | Current level | Can run locally | Missing |
|---|---|---|---|---|
| HTTP | HTTP | Container (local HTTP server) | Yes | Manual checklist |
| Zapier | HTTP | Written | No (cloud) | Everything |
| n8n | HTTP | Written | Yes (`n8nio/n8n`) | Everything |
| Make | HTTP | Written | No (cloud) | Everything |
| Slack | HTTP | Written | No (cloud) | Everything |
| Discord | HTTP | Written | No (cloud) | Everything |
| Telegram | HTTP | Written | No (cloud) | Everything |
| Datadog | HTTP | Written | No (cloud) | Everything |
| Splunk | HTTP | Written | Yes (`splunk/splunk`) | Everything |
| New Relic | HTTP | Written | No (cloud) | Everything |
| Loki | HTTP | Written | Yes (`grafana/loki`) | Everything |
| Elasticsearch | HTTP | Written | Yes | Everything |
| OpenSearch | HTTP | Written | Yes | Everything |
| ClickHouse | HTTP | Written | Yes | Everything |
| Tinybird | HTTP | Written | Yes (Tinybird Local) | Everything |
| InfluxDB | HTTP | Written | Yes (`influxdb:2`) | Everything |
| Mixpanel | HTTP | Written | No (cloud) | Everything |
| PostHog | HTTP | Written | Cloud recommended | Everything |
| Ably | HTTP | Written | No (cloud) | Everything |
| Pusher | HTTP | Written | No (cloud) | Everything |
| Supabase | HTTP | Written | Yes (`supabase start`) | Everything |
| Kafka | Kafka | Container | Yes | Manual checklist |
| Confluent | Kafka | Written | No (cloud) | Everything |
| Redpanda | Kafka | Written | Yes | Everything |
| RabbitMQ | AMQP | Container | Yes | Manual checklist |
| NATS | NATS | Container | Yes | Manual checklist |
| Redis | Redis Streams | Container | Yes | Manual checklist |
| MQTT | MQTT 3.1.1 | Container | Yes | Manual checklist |
| PostgreSQL | JDBC | Container | Yes | Manual checklist |
| TimescaleDB | JDBC | Written | Yes | Everything |
| CockroachDB | JDBC | Written | Yes | Everything |
| MySQL | JDBC | Written | Yes | Everything |

Container tests last passed on 2026-12-11. Update this table, with the date, each time a connector moves up a level.

## What "verified" means

A connector is verified when every item below passes through the app, against the real service, and
the result is recorded in the [log](#verification-log).

Connection:

1. **Test passes**: with correct settings, "Probar conexión" answers OK with a latency and a message
   that names the service.
2. **Wrong credentials**: with a wrong password, token or key, the test fails with a message that
   starts with "Authentication failed".
3. **Unreachable**: with a wrong host or port, the test fails within the timeout (10 s by default)
   with a message that names the address.
4. **Secrets**: after saving, the connection screen shows the secret as set but never its value, and
   editing the connection without retyping the secret keeps it.

Destination (from a running stream, unless the connector only makes sense elsewhere):

5. **Events arrive**: they show up in the service, readable, with the fields the stream sends.
6. **Counters**: the destination shows status Sending, a growing sent count and the per-minute chart.
7. **Grouping**: for batched connectors, a batch size of 5 sends groups of 5, and the batch interval
   sends whatever is waiting when it runs out.
8. **Every format the service offers** (JSON, NDJSON, CSV, AVRO) arrives readable.
9. **Compression**: every compression the service accepts (gzip, and zstd on ClickHouse and HTTP)
   arrives readable.
10. **Partition key** (Kafka, Confluent, Redpanda, RabbitMQ, Redis): events carry the key's value.
11. **Failure**: stop the service, or break the credentials, while the stream runs. The destination
    turns to Error with a readable message, and recovers by itself once the service is back.
12. **Chaos**: with "Aplicar caos" on and stream chaos active, broken and repeated events arrive as
    the stream sent them. With it off, only clean events arrive.

Other owners (once per driver, not per connector):

13. **Resource**: creating, updating and deleting a record sends `{"op": "created", ...}` and so on,
    only for the changes picked.
14. **Webhook**: each event the webhook fires arrives as a copy of its body.

## Before you start

You need:

- Docker Desktop, able to pull images (`docker pull hello-world` works).
- The server and the app running (see the main README), signed in.
- A project with a running stream. The "Sensores" template at 60 events per minute is enough.

Two things to keep in mind:

- **The server runs on your machine, not in Docker.** A service published on a local port (for
  example `-p 9092:9092`) is reached at `localhost:9092` from the connection form.
- **Private addresses are allowed by default.** If `MOCKLYRE_WEBHOOKS_ALLOW_PRIVATE_TARGETS=false`
  is set, connections to `localhost` are refused on purpose.

## Tutorial: verify one connector

This walk-through uses RabbitMQ. The steps are the same for every connector; only the commands that
start the service and read what arrived change (see [Per connector](#per-connector)).

**1. Start the service.**

```sh
docker run -d --name mk-rabbit -p 5672:5672 -p 15672:15672 rabbitmq:4-management
```

**2. Prepare where events land.** Open http://localhost:15672 (guest / guest). Under Exchanges, add
an exchange `events` of type `fanout`. Under Queues, add a queue `check` and bind it to `events`.

**3. Create the connection.** In the app, open Conectores, add a RabbitMQ connection: host
`localhost`, port `5672`, vhost `/`, user `guest`, password `guest`, TLS off. Save.

**4. Test it (checks 1 to 4).**

- Press "Probar conexión": it answers OK with a latency.
- Edit the password to `wrong` and test: it fails with "Authentication failed". Put it back.
- Edit the host to `localhost2` and test: it fails naming the host. Put it back.
- Reopen the connection: the password shows as set, not its value.

**5. Add a destination (checks 5 to 10).** Open the running stream, add a destination with this
connection, target `events`, format JSON. Within seconds:

- The `check` queue in the management UI shows messages. Use "Get messages" to read one: it is the
  stream's event as JSON.
- The destination shows Sending and its count grows.
- Change the format to CSV and AVRO and read a message each time. AVRO is binary: check that its
  content type is `avro/binary` and that it is not empty.
- Set a partition key, such as `sensorId`: each message's routing key is that field's value.

**6. Break it (check 11).** Run `docker stop mk-rabbit`. Within a few seconds the destination turns
to Error and says why. Run `docker start mk-rabbit`: it goes back to Sending on its own.

**7. Chaos (check 12).** Turn on broken JSON and duplicates in the stream's Caos tab. With "Aplicar
caos" off, only valid, unrepeated messages arrive. Turn it on: broken and repeated ones arrive too.

**8. Record the result** in the [log](#verification-log), and move the connector up in the
[status table](#status).

**9. Clean up.**

```sh
docker rm -f mk-rabbit
```

## Per connector

For each one: how to run it, what to put in the connection form, and how to see what arrived.
Container names start with `mk-` so they are easy to find and remove (`docker rm -f mk-...`).

### Message brokers

**Kafka**

```sh
docker run -d --name mk-kafka -p 9092:9092 apache/kafka:4.4.0
```

- Connection: bootstrap servers `localhost:9092`, security protocol `PLAINTEXT`.
- Read:
  ```sh
  docker exec mk-kafka /opt/kafka/bin/kafka-console-consumer.sh \
    --bootstrap-server localhost:9092 --topic events --from-beginning --property print.key=true
  ```
- Also check SASL. A local broker needs its own SASL setup, so it is simpler to check SASL with
  Confluent.

**Redpanda**

```sh
docker run -d --name mk-redpanda -p 9092:9092 docker.redpanda.com/redpandadata/redpanda:latest \
  redpanda start --overprovisioned --smp 1 --memory 1G \
  --kafka-addr PLAINTEXT://0.0.0.0:9092 --advertise-kafka-addr PLAINTEXT://localhost:9092
```

- Connection: as Kafka.
- Read: `docker exec mk-redpanda rpk topic consume events`.

**Confluent Cloud** (cloud only)

- Create a free basic cluster at confluent.cloud, a topic, and an API key for the cluster.
- Connection: bootstrap server from Cluster settings, API key and secret. It always uses SASL_SSL
  with PLAIN.
- Read: the topic's Messages tab.

**RabbitMQ**: see the [tutorial](#tutorial-verify-one-connector). With TLS on, the default port is
5671 and the broker needs a certificate from a trusted authority.

**NATS**

```sh
docker run -d --name mk-nats -p 4222:4222 nats:2
docker run --rm -it natsio/nats-box nats sub -s nats://host.docker.internal:4222 ">"
```

- Connection: URL `nats://localhost:4222`.
- Token check: run the server with `--auth s3cret`, then test the token `s3cret` and a wrong one.

**Redis**

```sh
docker run -d --name mk-redis -p 6379:6379 redis:8
```

- Connection: host `localhost`, port `6379`, TLS off.
- Read: `docker exec mk-redis redis-cli XRANGE events - +`. Each entry has `data`, and `type` and
  `key` when they apply.
- Password check: run with `redis-server --requirepass s3cret`.

**MQTT**

```sh
docker run -d --name mk-mqtt -p 1883:1883 eclipse-mosquitto:2 mosquitto -c /mosquitto-no-auth.conf
docker exec mk-mqtt mosquitto_sub -t "#" -v
```

- Connection: URL `tcp://localhost:1883` (`mqtt://` works too).
- Credentials check: needs a Mosquitto password file. Document the setup used in the log.

### Databases

The destination's target is a table. If it does not exist, it is created with `received_at` and
`event` (the whole event as JSON). If it exists, each field goes into the column of the same name.
Check both cases.

**PostgreSQL**

```sh
docker run -d --name mk-pg -p 5433:5432 -e POSTGRES_PASSWORD=s3cret postgres:18
docker exec -it mk-pg psql -U postgres -c "SELECT * FROM events ORDER BY received_at DESC LIMIT 5"
```

- Connection: host `localhost`, port `5433`, database `postgres`, user `postgres`, TLS off.

**TimescaleDB**

```sh
docker run -d --name mk-timescale -p 5434:5432 -e POSTGRES_PASSWORD=s3cret timescale/timescaledb:latest-pg17
```

- Connection: as PostgreSQL, port `5434`.

**CockroachDB**

```sh
docker run -d --name mk-cockroach -p 26257:26257 cockroachdb/cockroach:latest start-single-node --insecure
docker exec -it mk-cockroach cockroach sql --insecure -e "SELECT * FROM defaultdb.events LIMIT 5"
```

- Connection: host `localhost`, port `26257`, database `defaultdb`, user `root`, TLS off.

**MySQL**

```sh
docker run -d --name mk-mysql -p 3307:3306 -e MYSQL_ROOT_PASSWORD=s3cret -e MYSQL_DATABASE=app mysql:8.4
docker exec -it mk-mysql mysql -uroot -ps3cret app -e "SELECT * FROM events LIMIT 5"
```

- Connection: host `localhost`, port `3307`, database `app`, user `root`, TLS off.

For every database, also check TLS on against a server with a trusted certificate (a managed
database such as Neon, Supabase Postgres or PlanetScale).

### Search, logs and analytics databases

**Elasticsearch**

```sh
docker run -d --name mk-es -p 9200:9200 -e discovery.type=single-node \
  -e xpack.security.enabled=true -e xpack.security.http.ssl.enabled=false \
  -e ELASTIC_PASSWORD=s3cret docker.elastic.co/elasticsearch/elasticsearch:9.1.0
curl -u elastic:s3cret -X POST localhost:9200/_security/api_key \
  -H "Content-Type: application/json" -d '{"name":"mocklyre"}'
```

- Connection: URL `http://localhost:9200`, API key = the `encoded` value of the answer.
- Read: `curl -u elastic:s3cret "localhost:9200/events/_search?pretty"`.
- Also check that a rejected document (for example, a field mapped as a number that receives text)
  shows "The index refused events".

**OpenSearch**

```sh
docker run -d --name mk-os -p 9201:9200 -e discovery.type=single-node \
  -e DISABLE_SECURITY_PLUGIN=true opensearchproject/opensearch:3
```

- Connection: URL `http://localhost:9201`.
- Read: `curl "localhost:9201/events/_search?pretty"`.
- Credentials can only be checked with the security plugin on, which serves HTTPS with its own
  certificate. See [Known gaps](#known-gaps).

**ClickHouse**

```sh
docker run -d --name mk-ch -p 8123:8123 -e CLICKHOUSE_USER=mocklyre -e CLICKHOUSE_PASSWORD=s3cret \
  -e CLICKHOUSE_DB=eventos clickhouse/clickhouse-server
```

- The table must exist, with the stream's fields as columns:
  ```sh
  docker exec mk-ch clickhouse-client -u mocklyre --password s3cret -q \
    "CREATE TABLE eventos.events (sensorId String, temperature Float64) ENGINE = MergeTree ORDER BY tuple()"
  ```
- Connection: URL `http://localhost:8123`, database `eventos`, user `mocklyre`.
- Read: `SELECT * FROM eventos.events`. Check NDJSON and CSV, with no compression, gzip and zstd.
- Also check what happens when the events have fields the table lacks. Today the insert fails; see
  [Known gaps](#known-gaps).

**InfluxDB**

```sh
docker run -d --name mk-influx -p 8086:8086 \
  -e DOCKER_INFLUXDB_INIT_MODE=setup -e DOCKER_INFLUXDB_INIT_USERNAME=admin \
  -e DOCKER_INFLUXDB_INIT_PASSWORD=s3cret123 -e DOCKER_INFLUXDB_INIT_ORG=mocklyre \
  -e DOCKER_INFLUXDB_INIT_BUCKET=eventos -e DOCKER_INFLUXDB_INIT_ADMIN_TOKEN=tok influxdb:2
```

- Connection: URL `http://localhost:8086`, organization `mocklyre`, bucket `eventos`, token `tok`.
- Read: Data Explorer at http://localhost:8086. Whole numbers arrive as integers, text as strings.
- Also test a bucket that does not exist: the test must say so.

**Loki**

```sh
docker run -d --name mk-loki -p 3100:3100 grafana/loki:3.5.0
curl -G localhost:3100/loki/api/v1/query_range --data-urlencode 'query={source="mocklyre"}'
```

- Connection: URL `http://localhost:3100`, no user.
- Credentials need Loki behind a proxy with basic auth, or Grafana Cloud. Check them on Grafana
  Cloud's free tier.

**Splunk**

```sh
docker run -d --name mk-splunk -p 8000:8000 -p 8088:8088 \
  -e SPLUNK_START_ARGS=--accept-license -e SPLUNK_GENERAL_TERMS=--accept-sgt-current-at-splunk-com \
  -e SPLUNK_PASSWORD=s3cret123 -e SPLUNK_HEC_TOKEN=00000000-0000-0000-0000-000000000000 \
  -e SPLUNK_HEC_SSL=false splunk/splunk:latest
```

- Connection: URL `http://localhost:8088`, token as above. Target index `main`.
- Read: search `index=main source=mocklyre` at http://localhost:8000 (admin / s3cret123).
- The test treats an empty event being refused (HTTP 400) as proof that the token works. Check this
  with a wrong token: it must fail as unauthorized, not pass.

**Tinybird**

- Run Tinybird Local (`docker run -d --name mk-tinybird -p 7181:7181 tinybirdco/tinybird-local`), or
  use a free cloud workspace.
- Create a data source whose schema matches the stream's fields.
- Connection: URL `http://localhost:7181` (or the workspace's API host), token with write scope.

### Product analytics

**PostHog**: use the free cloud project. The connection takes the host (`https://us.i.posthog.com`
or the EU one) and the project API key. Events show in Activity, under the destination's event name.
Check that a wrong key fails the test.

**Mixpanel**: free project. The token is the project token. Events show in Events. A project token is
not secret: the test cannot tell a wrong one from a right one. Write down how a wrong token behaves.

### Notifications and automation

**Slack**: create an app, turn on Incoming Webhooks and add one to a test channel. Each event arrives
as a message with its JSON. Check that a revoked webhook fails the test.

**Discord**: Channel settings, Integrations, Webhooks. Each event arrives as a message of up to about
1900 characters.

**Telegram**: create a bot with @BotFather, add it to a group, and get the chat id (for example from
`https://api.telegram.org/bot<token>/getUpdates` after writing in the group). The test fails if the
bot cannot see the chat.

**Zapier**: a Zap with a "Catch Hook" trigger. Events arrive as `{event, data}`.

**Make**: a scenario with a "Custom webhook". Same shape as Zapier.

**n8n**

```sh
docker run -d --name mk-n8n -p 5678:5678 n8nio/n8n
```

- Add a Webhook node (POST) and activate the workflow. Use the production URL, not the test one.

**HTTP (generic)**: any receiver works, for example `npx http-echo-server 3333` or a webhook.site URL.
Check JSON, NDJSON, gzip and zstd (the `Content-Encoding` header changes), and that the token arrives
as `Authorization: Bearer`.

### Realtime

**Ably**: free app. The API key is the full `appId.keyId:secret` value. Watch the channel in the
dashboard's Dev console.

**Pusher**: free Channels app. Use App ID, key, secret and cluster. Watch the Debug console. Requests
are signed: a wrong secret must fail the test.

**Supabase**: free project, or `supabase start` locally. URL and anon or service key. Listen to the
channel from the dashboard's Realtime inspector.

### Observability

**Datadog**: free trial. API key, and the site the account is on. Events arrive as logs with
`service` equal to the destination's target, in Logs, Explorer.

**New Relic**: free account. License or ingest key, region US or EU. Events arrive as logs with
`logtype` equal to the destination's target.

## Automated tests

```sh
cd mocklyre-server
./gradlew test --tests 'com.darvybm.mocklyre.connector.*'
```

| Test | What it covers | Needs |
|---|---|---|
| `PayloadsTest` | CSV, NDJSON, JSON arrays, Avro, gzip, InfluxDB lines | Nothing |
| `SecretBoxTest` | Encryption, wrong key, generated key file | Nothing |
| `CatalogParityTest` | Server and app catalogs list the same services, fields and formats | The app's sources |
| `ConnectorLiveTest` | API end to end with the generic HTTP driver | Docker (test database) |
| `DriverContainersTest` | Kafka, RabbitMQ, MQTT, Redis, NATS, PostgreSQL drivers | Docker, able to pull images |

Still to write:

- **Request-shape tests** for the 20 HTTP services besides generic HTTP: the exact path, headers and
  body each one sends, checked against a local receiver.
- **Container tests** for Elasticsearch, OpenSearch, ClickHouse, InfluxDB, Loki, Redpanda,
  TimescaleDB, CockroachDB and MySQL.

Automated tests do not replace the manual checklist: they run against containers on default
settings, not against the managed services people actually use.

## Known gaps

To decide before production. They do not block verification, but the log should note them when they
show up.

- **Self-signed certificates**: connections trust only certificates from known authorities. Local
  Splunk, OpenSearch with security, or a broker with its own certificate cannot be reached over TLS.
- **ClickHouse and Tinybird do not create the table**, and refuse events with fields the table
  lacks.
- **Compression per service**: the app offers every compression to every batched service. The server
  refuses the ones a service does not take.
- **Mixpanel**: a token cannot be checked without sending an event.
- **Resource changes** are sent with fields as stored, not with the project's naming convention.

## Verification log

One line per check run. A connector is verified when a single run passes all the checks that apply
to it.

| Date | Connector | Service and version | Checks passed | Checks failed | Who | Notes |
|---|---|---|---|---|---|---|
| | | | | | | |
