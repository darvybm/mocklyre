package com.darvybm.mockupapi.connector;

import com.darvybm.mockupapi.model.entity.Connection;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** Reads and writes a connection's settings, and seals and opens its secrets. */
@Component
public class ConnectionCodec {

  private static final TypeReference<LinkedHashMap<String, Object>> SETTINGS =
      new TypeReference<>() {};
  private static final TypeReference<LinkedHashMap<String, String>> SECRETS =
      new TypeReference<>() {};

  private final JsonMapper mapper;
  private final SecretBox box;

  public ConnectionCodec(JsonMapper mapper, SecretBox box) {
    this.mapper = mapper;
    this.box = box;
  }

  public Map<String, Object> settings(Connection connection) {
    return mapper.readValue(connection.getSettingsJson(), SETTINGS);
  }

  public String writeSettings(Map<String, Object> settings) {
    return mapper.writeValueAsString(settings);
  }

  /**
   * The secrets in clear.
   *
   * @throws IllegalStateException when they were sealed with another key
   */
  public Map<String, String> secrets(Connection connection) {
    return mapper.readValue(box.open(connection.getSealedSecrets()), SECRETS);
  }

  /** The names of the secrets that have a value, without opening them. */
  public Map<String, String> secretsOrEmpty(Connection connection) {
    try {
      return secrets(connection);
    } catch (IllegalStateException e) {
      return Map.of();
    }
  }

  public String seal(Map<String, String> secrets) {
    return box.seal(mapper.writeValueAsString(secrets));
  }

  /** The connection as its driver uses it. */
  public ConnectionConfig config(Connection connection) {
    ConnectorKind kind =
        ConnectorKind.of(connection.getKind())
            .orElseThrow(
                () -> new IllegalStateException("Unknown service " + connection.getKind()));
    return new ConnectionConfig(kind, settings(connection), secrets(connection));
  }
}
