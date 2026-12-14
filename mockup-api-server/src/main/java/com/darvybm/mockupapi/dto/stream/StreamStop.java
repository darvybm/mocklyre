package com.darvybm.mockupapi.dto.stream;

import com.darvybm.mockupapi.model.enums.StreamStopKind;

/** A stream pauses itself after this many events or minutes of sending. */
public record StreamStop(StreamStopKind kind, int value) {}
