package com.darvybm.mocklyre.dto.stream;

/** A state a source can move to next, with how likely it is against the others. */
public record StreamStateNext(String to, int weight) {}
