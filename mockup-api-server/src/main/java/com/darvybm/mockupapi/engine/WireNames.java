package com.darvybm.mockupapi.engine;

import com.darvybm.mockupapi.model.enums.NamingConvention;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/**
 * Property names as the project's mock API writes them: as defined, or in snake_case. Records are
 * stored with their fields' own names; this converts on the way out and back on the way in.
 */
public final class WireNames {

  private final NamingConvention convention;

  public WireNames(NamingConvention convention) {
    this.convention = convention;
  }

  String toWire(String name) {
    if (convention != NamingConvention.SNAKE_CASE) {
      return name;
    }
    StringBuilder out = new StringBuilder(name.length() + 4);
    for (int i = 0; i < name.length(); i++) {
      char c = name.charAt(i);
      if (Character.isUpperCase(c)) {
        if (i > 0 && name.charAt(i - 1) != '_') {
          out.append('_');
        }
        out.append(Character.toLowerCase(c));
      } else {
        out.append(c);
      }
    }
    return out.toString().toLowerCase(Locale.ROOT);
  }

  /** The stored name of a property sent by a client, among the known names; else as sent. */
  String fromWire(String wire, Iterable<String> known) {
    for (String name : known) {
      if (toWire(name).equals(wire) || name.equals(wire)) {
        return name;
      }
    }
    return wire;
  }

  /** A value with every property name of its objects, at any depth, as the wire writes them. */
  public @Nullable Object out(@Nullable Object value) {
    if (convention != NamingConvention.SNAKE_CASE) {
      return value;
    }
    if (value instanceof Map<?, ?> map) {
      Map<String, Object> converted = new LinkedHashMap<>();
      map.forEach((key, item) -> converted.put(toWire(String.valueOf(key)), out(item)));
      return converted;
    }
    if (value instanceof List<?> list) {
      List<Object> converted = new ArrayList<>(list.size());
      list.forEach(item -> converted.add(out(item)));
      return converted;
    }
    return value;
  }
}
