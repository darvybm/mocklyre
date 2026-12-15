package com.darvybm.mocklyre.service;

/** Many records were written at once: a list generated, imported, copied or restored. */
public record RecordsLoadedEvent(int count) {}
