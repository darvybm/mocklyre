package com.darvybm.mockupapi.dto.response;

/** A line of a file that could not be read, and why. */
public record StreamReplaySkipped(int line, String reason) {}
