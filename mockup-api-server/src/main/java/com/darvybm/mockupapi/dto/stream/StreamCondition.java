package com.darvybm.mockupapi.dto.stream;

import com.darvybm.mockupapi.model.enums.StreamConditionOperator;

/** A live value compared with a number, such as battery below 10. */
public record StreamCondition(String value, StreamConditionOperator operator, double number) {

  /** Whether a value meets it. */
  public boolean meets(double current) {
    return switch (operator) {
      case LT -> current < number;
      case LTE -> current <= number;
      case GT -> current > number;
      case GTE -> current >= number;
      case EQ -> current == number;
      case NEQ -> current != number;
    };
  }
}
