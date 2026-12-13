package com.darvybm.mockupapi.portability;

import com.darvybm.mockupapi.exception.InvalidField;
import com.darvybm.mockupapi.exception.InvalidFieldsException;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;

/**
 * Where the records of an imported file wait while the rest of it is read. A document is small
 * except for its records, so reading a file builds the tree of everything else and copies each
 * resource's records to a temporary file, one JSON line per record, leaving an empty list in the
 * tree as a stand-in. Applying the document then streams them from there to the database. Memory
 * holds one record at a time whatever the size of the file; the disk holds them once.
 *
 * <p>Closing deletes the files; the service closes it when the import ends, however it ends.
 */
public final class RecordSpools implements AutoCloseable {

  private static final TypeReference<LinkedHashMap<String, Object>> RECORD =
      new TypeReference<>() {};

  private final JsonMapper mapper;
  // By identity: each stand-in is an empty list, equal to any other.
  private final Map<ArrayNode, Path> files = new IdentityHashMap<>();
  private final List<BufferedReader> open = new ArrayList<>();

  RecordSpools(JsonMapper mapper) {
    this.mapper = mapper;
  }

  /** For a document read from text: its records are in the tree already. */
  public static RecordSpools none(JsonMapper mapper) {
    return new RecordSpools(mapper);
  }

  /**
   * Copies the list of records the parser stands on ('[') to a file, and returns the stand-in to
   * put in the tree in its place.
   */
  ArrayNode spool(JsonParser parser, String at) {
    try {
      Path file = Files.createTempFile("mockeus-records-", ".jsonl");
      ArrayNode standIn = mapper.createArrayNode();
      files.put(standIn, file);
      try (BufferedWriter out = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
        for (JsonToken token = parser.nextToken();
            token != JsonToken.END_ARRAY;
            token = parser.nextToken()) {
          if (token != JsonToken.START_OBJECT) {
            throw new InvalidFieldsException(
                List.of(new InvalidField(at, "must be a list of objects")));
          }
          // One record read from the file (JSON or YAML) and written as one line of JSON. The
          // records after it are not "trailing" content, so that check is off.
          JsonNode record =
              mapper
                  .readerFor(JsonNode.class)
                  .without(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                  .readValue(parser);
          out.write(mapper.writeValueAsString(record));
          out.newLine();
        }
      }
      return standIn;
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /** The records of a resource piece, from its file when it was spooled, else from the tree. */
  public Iterator<Map<String, Object>> records(ArrayNode records) {
    Path file = files.get(records);
    if (file == null) {
      Iterator<JsonNode> nodes = records.iterator();
      return new Iterator<>() {
        @Override
        public boolean hasNext() {
          return nodes.hasNext();
        }

        @Override
        public Map<String, Object> next() {
          return mapper.convertValue(nodes.next(), RECORD);
        }
      };
    }
    try {
      BufferedReader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8);
      open.add(reader);
      return new Iterator<>() {
        private String line = reader.readLine();

        @Override
        public boolean hasNext() {
          return line != null;
        }

        @Override
        public Map<String, Object> next() {
          if (line == null) {
            throw new NoSuchElementException();
          }
          Map<String, Object> record = mapper.readValue(line, RECORD);
          try {
            line = reader.readLine();
          } catch (IOException e) {
            throw new UncheckedIOException(e);
          }
          return record;
        }
      };
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  @Override
  public void close() {
    for (BufferedReader reader : open) {
      try {
        reader.close();
      } catch (IOException ignored) {
        // Deleting the file below is what matters.
      }
    }
    for (Path file : files.values()) {
      try {
        Files.deleteIfExists(file);
      } catch (IOException ignored) {
        // A temporary file left behind goes with the system's temporary files.
      }
    }
  }
}
