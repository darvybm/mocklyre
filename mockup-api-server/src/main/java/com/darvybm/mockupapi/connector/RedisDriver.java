package com.darvybm.mockupapi.connector;

import static com.darvybm.mockupapi.connector.ConnectorField.HOST;
import static com.darvybm.mockupapi.connector.ConnectorField.PASSWORD;
import static com.darvybm.mockupapi.connector.ConnectorField.PORT;
import static com.darvybm.mockupapi.connector.ConnectorField.TLS;

import io.lettuce.core.RedisClient;
import io.lettuce.core.RedisCommandExecutionException;
import io.lettuce.core.RedisConnectionException;
import io.lettuce.core.RedisURI;
import io.lettuce.core.api.StatefulRedisConnection;
import io.lettuce.core.api.sync.RedisCommands;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Redis Streams: each event is added to the stream (XADD) with its JSON under "data", its type
 * under "type" and the partition key's value under "key", when there are.
 */
@Component
public class RedisDriver implements ConnectorDriver {

  private final Network network;

  public RedisDriver(Network network) {
    this.network = network;
  }

  @Override
  public ConnectorKind.Driver driver() {
    return ConnectorKind.Driver.REDIS;
  }

  @Override
  public String test(ConnectionConfig config, Duration timeout) throws Exception {
    RedisClient client = RedisClient.create();
    try (StatefulRedisConnection<String, String> connection = connect(client, config, timeout)) {
      connection.sync().ping();
      return "Connected to Redis at " + config.required(HOST);
    } finally {
      client.shutdown(Duration.ZERO, Duration.ofSeconds(2));
    }
  }

  @Override
  public Sink open(ConnectionConfig config, Duration timeout) throws Exception {
    RedisClient client = RedisClient.create();
    StatefulRedisConnection<String, String> connection;
    try {
      connection = connect(client, config, timeout);
    } catch (RuntimeException e) {
      client.shutdown(Duration.ZERO, Duration.ofSeconds(2));
      throw e;
    }
    RedisCommands<String, String> commands = connection.sync();
    return new Sink() {
      @Override
      public void send(Outgoing outgoing) {
        for (Outgoing.Item item : outgoing.items()) {
          Map<String, String> fields = new LinkedHashMap<>();
          fields.put("data", item.json());
          if (item.type() != null) {
            fields.put("type", item.type());
          }
          String key = outgoing.keyOf(item);
          if (key != null) {
            fields.put("key", key);
          }
          commands.xadd(outgoing.target(), fields);
        }
      }

      @Override
      public void close() {
        connection.close();
        client.shutdown(Duration.ZERO, Duration.ofSeconds(2));
      }
    };
  }

  private StatefulRedisConnection<String, String> connect(
      RedisClient client, ConnectionConfig config, Duration timeout) {
    String host = config.required(HOST);
    network.check(host);
    RedisURI.Builder uri =
        RedisURI.builder()
            .withHost(host)
            .withPort(config.number(PORT, 6379))
            .withSsl(config.flag(TLS))
            .withTimeout(timeout);
    String password = config.text(PASSWORD);
    if (password != null) {
      uri.withPassword(password.toCharArray());
    }
    try {
      return client.connect(uri.build());
    } catch (RedisConnectionException e) {
      String why = ConnectorException.describe(e);
      if (why.contains("WRONGPASS") || why.contains("NOAUTH") || why.contains("invalid password")) {
        throw new ConnectorException("Authentication failed: the password was rejected", e);
      }
      throw new ConnectorException("Could not reach " + host + ": " + why, e);
    } catch (RedisCommandExecutionException e) {
      throw new ConnectorException("Authentication failed: " + e.getMessage(), e);
    }
  }
}
