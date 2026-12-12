package com.darvybm.mockupapi.connector;

import java.util.Map;
import org.jspecify.annotations.Nullable;

/** A connection as its driver uses it: the service, its settings and its secrets in clear. */
public record ConnectionConfig(
    ConnectorKind kind, Map<String, Object> settings, Map<String, String> secrets) {

  /** A setting or a secret as text, with the field's default; null when empty. */
  public @Nullable String text(ConnectorField field) {
    Object value = field.secret() ? secrets.get(field.key()) : settings.get(field.key());
    if (value == null && field.defaultValue() != null) {
      value = field.defaultValue();
    }
    if (value == null) {
      return null;
    }
    String text = String.valueOf(value).strip();
    return text.isEmpty() ? null : text;
  }

  /** A required value; the connection's check makes sure it is there. */
  public String required(ConnectorField field) {
    String value = text(field);
    if (value == null) {
      throw new ConnectorException("Missing value for " + field.key());
    }
    return value;
  }

  public int number(ConnectorField field, int fallback) {
    Object value = settings.get(field.key());
    if (value instanceof Number number) {
      return number.intValue();
    }
    if (value instanceof String text && !text.isBlank()) {
      try {
        return Integer.parseInt(text.strip());
      } catch (NumberFormatException e) {
        return fallback;
      }
    }
    return fallback;
  }

  public boolean flag(ConnectorField field) {
    Object value = settings.get(field.key());
    if (value == null) {
      value = field.defaultValue();
    }
    return value instanceof Boolean on ? on : Boolean.parseBoolean(String.valueOf(value));
  }
}
