package com.darvybm.mockupapi.connector;

import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * A field a connection asks for, as the app's catalog (features/connectors/catalog.ts) defines it:
 * the same name, kind of value, and whether it is secret or required.
 */
public enum ConnectorField {
  BOOTSTRAP_SERVERS("bootstrapServers", Type.TEXT, false, true),
  SECURITY_PROTOCOL(
      "securityProtocol",
      Type.SELECT,
      false,
      false,
      "SASL_SSL",
      "PLAINTEXT",
      "SSL",
      "SASL_PLAINTEXT",
      "SASL_SSL"),
  SASL_MECHANISM(
      "saslMechanism",
      Type.SELECT,
      false,
      false,
      "PLAIN",
      "PLAIN",
      "SCRAM-SHA-256",
      "SCRAM-SHA-512"),
  USERNAME("username", Type.TEXT, false, false),
  PASSWORD("password", Type.TEXT, true, false),
  API_KEY("apiKey", Type.TEXT, true, true),
  API_SECRET("apiSecret", Type.TEXT, true, false),
  URL("url", Type.TEXT, false, true),
  HOST("host", Type.TEXT, false, true),
  PORT("port", Type.NUMBER, false, false),
  DATABASE("database", Type.TEXT, false, true),
  VHOST("vhost", Type.TEXT, false, false, "/"),
  TLS("tls", Type.SWITCH, false, false, true),
  TOKEN("token", Type.TEXT, true, true),
  APP_ID("appId", Type.TEXT, false, true),
  CLUSTER("cluster", Type.TEXT, false, true),
  SITE(
      "site",
      Type.SELECT,
      false,
      false,
      "datadoghq.com",
      "datadoghq.com",
      "us3.datadoghq.com",
      "us5.datadoghq.com",
      "datadoghq.eu"),
  WEBHOOK_URL("webhookUrl", Type.TEXT, true, true),
  BOT_TOKEN("botToken", Type.TEXT, true, true),
  CHAT_ID("chatId", Type.TEXT, false, true),
  ORGANIZATION("organization", Type.TEXT, false, true),
  BUCKET("bucket", Type.TEXT, false, true),
  DATA_REGION("dataRegion", Type.SELECT, false, false, "US", "US", "EU");

  /** The kind of value: text, a whole number, on or off, or one of some options. */
  public enum Type {
    TEXT,
    NUMBER,
    SWITCH,
    SELECT
  }

  public static final int MAX_TEXT = 2000;

  private final String key;
  private final Type type;
  private final boolean secret;
  private final boolean required;
  private final @Nullable Object defaultValue;
  private final List<String> options;

  ConnectorField(String key, Type type, boolean secret, boolean required) {
    this(key, type, secret, required, (Object) null);
  }

  ConnectorField(
      String key,
      Type type,
      boolean secret,
      boolean required,
      @Nullable Object defaultValue,
      String... options) {
    this.key = key;
    this.type = type;
    this.secret = secret;
    this.required = required;
    this.defaultValue = defaultValue;
    this.options = List.of(options);
  }

  /** Its name in settings and secrets, as the app sends it. */
  public String key() {
    return key;
  }

  public Type type() {
    return type;
  }

  public boolean secret() {
    return secret;
  }

  public boolean required() {
    return required;
  }

  public @Nullable Object defaultValue() {
    return defaultValue;
  }

  public List<String> options() {
    return options;
  }
}
