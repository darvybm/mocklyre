package com.darvybm.mockupapi.service;

import com.darvybm.mockupapi.exception.BadRequestException;
import java.io.InputStream;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.NoSuchElementException;
import org.jspecify.annotations.Nullable;
import tools.jackson.core.JacksonException;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectReader;
import tools.jackson.databind.json.JsonMapper;

/**
 * The records of a JSON file read one at a time as the bytes arrive: a list of objects, or a single
 * object. Only the record being read is in memory, so a file of any size streams straight from the
 * request to the database (see {@link ResourceData#replace}).
 */
final class RecordStream implements Iterator<Map<String, Object>>, AutoCloseable {

  private static final TypeReference<LinkedHashMap<String, Object>> RECORD =
      new TypeReference<>() {};
  private static final String NOT_RECORDS = "The file must be a JSON object or a list of objects";

  private final ObjectReader mapper;
  private final JsonParser parser;
  private final boolean list;
  private @Nullable JsonToken next;
  private boolean single;

  private RecordStream(JsonMapper mapper, JsonParser parser, boolean list) {
    this.mapper = mapper.readerFor(RECORD).without(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    this.parser = parser;
    this.list = list;
    this.single = !list;
  }

  /** Opens the stream on its first token: '[' for a list, '{' for one record. */
  static RecordStream open(JsonMapper mapper, InputStream body) {
    try {
      JsonParser parser = mapper.createParser(body);
      JsonToken first = parser.nextToken();
      if (first == JsonToken.START_ARRAY) {
        return new RecordStream(mapper, parser, true);
      }
      if (first == JsonToken.START_OBJECT) {
        return new RecordStream(mapper, parser, false);
      }
      parser.close();
      throw new BadRequestException(NOT_RECORDS);
    } catch (JacksonException e) {
      throw new BadRequestException(NOT_RECORDS);
    }
  }

  @Override
  public boolean hasNext() {
    if (!list) {
      return single;
    }
    try {
      if (next == null) {
        next = parser.nextToken();
      }
    } catch (JacksonException e) {
      throw new BadRequestException("The file is not valid JSON: " + e.getOriginalMessage());
    }
    if (next == JsonToken.END_ARRAY || next == null) {
      return false;
    }
    if (next != JsonToken.START_OBJECT) {
      throw new BadRequestException(NOT_RECORDS);
    }
    return true;
  }

  @Override
  public Map<String, Object> next() {
    if (!hasNext()) {
      throw new NoSuchElementException();
    }
    try {
      // The parser stands on the record's '{'; reading it moves to its '}'.
      Map<String, Object> record = mapper.readValue(parser);
      next = null;
      single = false;
      return record;
    } catch (JacksonException e) {
      throw new BadRequestException("The file is not valid JSON: " + e.getOriginalMessage());
    }
  }

  @Override
  public void close() {
    parser.close();
  }
}
