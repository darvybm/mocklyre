package com.darvybm.mockupapi.engine;

import org.springframework.http.HttpHeaders;

/** The response produced by the engine for an incoming request. */
public record EngineResponse(int status, HttpHeaders headers, byte[] body) {

  /** The status of a request that gets no answer: its connection is closed. */
  public static final int DROPPED = 0;

  /** No answer at all, as with no connection. */
  public static EngineResponse dropped() {
    return new EngineResponse(DROPPED, new HttpHeaders(), new byte[0]);
  }

  public boolean isDropped() {
    return status == DROPPED;
  }
}
