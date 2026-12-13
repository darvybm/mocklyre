package com.darvybm.mocklyre.dto.stream;

import com.darvybm.mocklyre.model.enums.StreamStopKind;

/** A stream pauses itself after this many events or minutes of sending. */
public record StreamStop(StreamStopKind kind, int value) {}
