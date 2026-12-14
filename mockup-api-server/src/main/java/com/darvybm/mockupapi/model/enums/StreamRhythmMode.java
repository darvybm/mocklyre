package com.darvybm.mockupapi.model.enums;

/** How the rate moves: steady, at random between two rates, in bursts, or following the day. */
public enum StreamRhythmMode {
  CONSTANT,
  RANDOM,
  BURSTS,
  DAILY
}
