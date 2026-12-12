package com.darvybm.mockupapi.connector;

/** Which table names a database destination takes. */
public final class SqlTables {

  private SqlTables() {}

  public static boolean valid(String table) {
    return SqlDriver.TABLE.matcher(table).matches();
  }
}
