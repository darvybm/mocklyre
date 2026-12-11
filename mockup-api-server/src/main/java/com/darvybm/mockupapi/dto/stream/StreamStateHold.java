package com.darvybm.mockupapi.dto.stream;

/** A live value held at a number while a source is in a state, such as a speed of 0. */
public record StreamStateHold(String value, double to) {}
