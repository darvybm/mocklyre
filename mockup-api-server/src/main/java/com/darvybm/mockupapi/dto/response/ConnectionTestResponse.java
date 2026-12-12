package com.darvybm.mockupapi.dto.response;

public record ConnectionTestResponse(
    boolean ok, String message, int latencyMs, ConnectionResponse connection) {}
