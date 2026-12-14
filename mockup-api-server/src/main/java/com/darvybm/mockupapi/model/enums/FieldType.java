package com.darvybm.mockupapi.model.enums;

/** Type of a resource field's values. */
public enum FieldType {
  STRING,
  INTEGER,
  NUMBER,
  BOOLEAN,
  DATE,
  UUID,
  OBJECT,
  ARRAY;

  /** Types a field needs to identify records, or to point to another resource's records. */
  public boolean canIdentify() {
    return this == INTEGER || this == UUID || this == STRING;
  }
}
