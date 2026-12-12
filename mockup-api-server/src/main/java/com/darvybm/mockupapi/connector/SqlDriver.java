package com.darvybm.mockupapi.connector;

import static com.darvybm.mockupapi.connector.ConnectorField.DATABASE;
import static com.darvybm.mockupapi.connector.ConnectorField.HOST;
import static com.darvybm.mockupapi.connector.ConnectorField.PASSWORD;
import static com.darvybm.mockupapi.connector.ConnectorField.PORT;
import static com.darvybm.mockupapi.connector.ConnectorField.TLS;
import static com.darvybm.mockupapi.connector.ConnectorField.USERNAME;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.SQLInvalidAuthorizationSpecException;
import java.sql.Statement;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * PostgreSQL, TimescaleDB, CockroachDB and MySQL. A table that does not exist is made with two
 * columns, received_at and event (the whole event as JSON). A table that exists gets each event's
 * fields in the columns of the same name; the fields it has no column for are left out, and an
 * "event" column, if it has one, takes the whole event.
 */
@Component
public class SqlDriver implements ConnectorDriver {

  /** A table, optionally in a schema: letters, digits and underscores. */
  static final Pattern TABLE =
      Pattern.compile("^[A-Za-z_][A-Za-z0-9_]*(\\.[A-Za-z_][A-Za-z0-9_]*)?$");

  private static final String WHOLE = "event";

  private final Payloads payloads;
  private final Network network;

  public SqlDriver(Payloads payloads, Network network) {
    this.payloads = payloads;
    this.network = network;
  }

  @Override
  public ConnectorKind.Driver driver() {
    return ConnectorKind.Driver.SQL;
  }

  @Override
  public String test(ConnectionConfig config, Duration timeout) throws Exception {
    try (Connection connection = connect(config, timeout);
        Statement statement = connection.createStatement()) {
      statement.execute("SELECT 1");
      DatabaseMetaData meta = connection.getMetaData();
      return "Connected to "
          + meta.getDatabaseProductName()
          + " "
          + meta.getDatabaseProductVersion();
    }
  }

  @Override
  public Sink open(ConnectionConfig config, Duration timeout) throws Exception {
    Connection connection = connect(config, timeout);
    boolean mysql = config.kind() == ConnectorKind.MYSQL;
    Map<String, Map<String, String>> tables = new HashMap<>();
    return new Sink() {
      @Override
      public void send(Outgoing outgoing) throws Exception {
        String table = outgoing.target();
        if (!TABLE.matcher(table).matches()) {
          throw new ConnectorException(
              "The table must be a name of letters, digits and underscores, or schema.table");
        }
        Map<String, String> columns = tables.get(table);
        if (columns == null) {
          columns = columns(connection, table, mysql);
          if (columns.isEmpty()) {
            create(connection, table, mysql);
            columns = columns(connection, table, mysql);
          }
          tables.put(table, columns);
        }
        insert(connection, table, columns, outgoing, mysql);
      }

      @Override
      public void close() {
        try {
          connection.close();
        } catch (SQLException e) {
          // Already closed.
        }
      }
    };
  }

  /** The table's columns, lower-cased, with their type; empty when it does not exist. */
  private static Map<String, String> columns(Connection connection, String table, boolean mysql)
      throws SQLException {
    String schema = null;
    String name = table;
    int dot = table.indexOf('.');
    if (dot > 0) {
      schema = table.substring(0, dot);
      name = table.substring(dot + 1);
    }
    Map<String, String> found = new LinkedHashMap<>();
    DatabaseMetaData meta = connection.getMetaData();
    for (String candidate : List.of(name, name.toLowerCase(Locale.ROOT))) {
      try (ResultSet rows =
          mysql
              ? meta.getColumns(
                  schema == null ? connection.getCatalog() : schema, null, candidate, null)
              : meta.getColumns(null, schema, candidate, null)) {
        while (rows.next()) {
          found.put(
              rows.getString("COLUMN_NAME").toLowerCase(Locale.ROOT),
              rows.getString("TYPE_NAME").toLowerCase(Locale.ROOT));
        }
      }
      if (!found.isEmpty()) {
        break;
      }
    }
    return found;
  }

  private static void create(Connection connection, String table, boolean mysql)
      throws SQLException {
    try (Statement statement = connection.createStatement()) {
      statement.execute(
          mysql
              ? "CREATE TABLE IF NOT EXISTS "
                  + quoted(table, true)
                  + " (id BIGINT AUTO_INCREMENT PRIMARY KEY,"
                  + " received_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),"
                  + " event JSON NOT NULL)"
              : "CREATE TABLE IF NOT EXISTS "
                  + quoted(table, false)
                  + " (received_at TIMESTAMPTZ NOT NULL DEFAULT now(), event JSONB NOT NULL)");
    }
  }

  private void insert(
      Connection connection,
      String table,
      Map<String, String> columns,
      Outgoing outgoing,
      boolean mysql)
      throws SQLException {
    // Events with the same fields share one statement, sent as a batch.
    Map<List<String>, List<Map<String, Object>>> groups = new LinkedHashMap<>();
    for (Outgoing.Item item : outgoing.items()) {
      Map<String, Object> row = new LinkedHashMap<>();
      item.event()
          .forEach((key, value) -> {
            String column = key.toLowerCase(Locale.ROOT);
            if (columns.containsKey(column) && !column.equals(WHOLE)) {
              row.put(column, value);
            }
          });
      if (columns.containsKey(WHOLE)) {
        row.put(WHOLE, item.event());
      }
      if (row.isEmpty()) {
        throw new ConnectorException(
            "The table "
                + table
                + " has no column for the event's fields ("
                + String.join(", ", item.event().keySet())
                + ") and no \"event\" column");
      }
      groups.computeIfAbsent(List.copyOf(row.keySet()), k -> new ArrayList<>()).add(row);
    }
    boolean auto = connection.getAutoCommit();
    connection.setAutoCommit(false);
    try {
      for (Map.Entry<List<String>, List<Map<String, Object>>> group : groups.entrySet()) {
        List<String> names = group.getKey();
        StringBuilder sql =
            new StringBuilder("INSERT INTO ").append(quoted(table, mysql)).append(" (");
        StringBuilder marks = new StringBuilder();
        for (int i = 0; i < names.size(); i++) {
          if (i > 0) {
            sql.append(", ");
            marks.append(", ");
          }
          sql.append(quoted(names.get(i), mysql));
          marks.append(placeholder(columns.get(names.get(i)), mysql));
        }
        sql.append(") VALUES (").append(marks).append(')');
        try (PreparedStatement statement = connection.prepareStatement(sql.toString())) {
          for (Map<String, Object> row : group.getValue()) {
            int index = 1;
            for (String name : names) {
              statement.setObject(index++, value(row.get(name)));
            }
            statement.addBatch();
          }
          statement.executeBatch();
        }
      }
      connection.commit();
    } catch (SQLException e) {
      connection.rollback();
      throw new ConnectorException("The database refused the events: " + e.getMessage(), e);
    } finally {
      connection.setAutoCommit(auto);
    }
  }

  /** Values go as text, numbers and booleans as they are; the database converts them. */
  private @Nullable Object value(@Nullable Object value) {
    return switch (value) {
      case null -> null;
      case Number number -> number;
      case Boolean flag -> flag;
      case Map<?, ?> map -> payloads.json(map);
      case Collection<?> list -> payloads.json(list);
      default -> String.valueOf(value);
    };
  }

  private static String placeholder(@Nullable String type, boolean mysql) {
    if (!mysql && type != null && (type.equals("json") || type.equals("jsonb"))) {
      return "CAST(? AS " + type + ")";
    }
    return "?";
  }

  private static String quoted(String identifier, boolean mysql) {
    String quote = mysql ? "`" : "\"";
    StringBuilder out = new StringBuilder();
    for (String part : identifier.split("\\.")) {
      if (!out.isEmpty()) {
        out.append('.');
      }
      out.append(quote).append(part).append(quote);
    }
    return out.toString();
  }

  private Connection connect(ConnectionConfig config, Duration timeout) throws SQLException {
    String host = config.required(HOST);
    network.check(host);
    String database = config.required(DATABASE);
    boolean tls = config.flag(TLS);
    int seconds = Math.max(1, (int) timeout.toSeconds());
    String url =
        switch (config.kind()) {
          case MYSQL ->
              "jdbc:mysql://"
                  + host
                  + ":"
                  + config.number(PORT, 3306)
                  + "/"
                  + encode(database)
                  + "?sslMode="
                  + (tls ? "REQUIRED" : "DISABLED")
                  + "&allowPublicKeyRetrieval="
                  + !tls
                  + "&connectTimeout="
                  + timeout.toMillis()
                  + "&socketTimeout="
                  + timeout.toMillis() * 3
                  + "&rewriteBatchedStatements=true";
          default ->
              "jdbc:postgresql://"
                  + host
                  + ":"
                  + config.number(PORT, config.kind() == ConnectorKind.COCKROACHDB ? 26257 : 5432)
                  + "/"
                  + encode(database)
                  + "?sslmode="
                  + (tls ? "require" : "disable")
                  + "&stringtype=unspecified"
                  + "&connectTimeout="
                  + seconds
                  + "&socketTimeout="
                  + seconds * 3
                  + "&ApplicationName=mockeus";
        };
    Properties properties = new Properties();
    if (config.text(USERNAME) != null) {
      properties.setProperty("user", config.text(USERNAME));
    }
    if (config.text(PASSWORD) != null) {
      properties.setProperty("password", config.text(PASSWORD));
    }
    try {
      return DriverManager.getConnection(url, properties);
    } catch (SQLInvalidAuthorizationSpecException e) {
      throw new ConnectorException("Authentication failed: " + e.getMessage(), e);
    } catch (SQLException e) {
      String state = e.getSQLState();
      if ("28P01".equals(state) || "28000".equals(state)) {
        throw new ConnectorException("Authentication failed: " + e.getMessage(), e);
      }
      throw new ConnectorException("Could not connect to " + host + ": " + e.getMessage(), e);
    }
  }

  private static String encode(String value) {
    return URLEncoder.encode(value, StandardCharsets.UTF_8);
  }
}
