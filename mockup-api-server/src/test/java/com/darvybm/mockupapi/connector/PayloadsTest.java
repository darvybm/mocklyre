package com.darvybm.mockupapi.connector;

import static org.assertj.core.api.Assertions.assertThat;

import com.darvybm.mockupapi.model.enums.DestinationCompression;
import com.darvybm.mockupapi.model.enums.DestinationFormat;
import java.io.ByteArrayInputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;
import org.apache.avro.Schema;
import org.apache.avro.generic.GenericData;
import org.apache.avro.generic.GenericRecord;
import org.apache.avro.message.BinaryMessageDecoder;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class PayloadsTest {

  private final Payloads payloads = new Payloads(JsonMapper.builder().build());

  private static Map<String, Object> event() {
    Map<String, Object> event = new LinkedHashMap<>();
    event.put("id", 7);
    event.put("name", "Ana, \"la\" grande");
    event.put("price", 12.5);
    event.put("paid", true);
    event.put("tags", List.of("a", "b"));
    event.put("address", Map.of("city", "Lima"));
    event.put("note", null);
    return event;
  }

  @Test
  void writesCsvWithAHeaderAndQuotesWhatNeedsIt() {
    String csv = payloads.csv(List.of(event(), Map.of("id", 8, "extra", "x")));

    assertThat(csv.split("\r\n"))
        .containsExactly(
            "id,name,price,paid,tags,address,note,extra",
            "7,\"Ana, \"\"la\"\" grande\",12.5,true,\"[\"\"a\"\",\"\"b\"\"]\",\"{\"\"city\"\":\"\"Lima\"\"}\",,",
            "8,,,,,,,x");
  }

  @Test
  void writesOneLinePerEventAsNdjsonAndAnArrayAsJson() {
    List<Map<String, Object>> events = List.of(Map.of("a", 1), Map.of("a", 2));

    assertThat(new String(payloads.batch(events, DestinationFormat.NDJSON), StandardCharsets.UTF_8))
        .isEqualTo("{\"a\":1}\n{\"a\":2}\n");
    assertThat(new String(payloads.batch(events, DestinationFormat.JSON), StandardCharsets.UTF_8))
        .isEqualTo("[{\"a\":1},{\"a\":2}]");
  }

  @Test
  void writesAvroThatAReaderOfTheSameSchemaDecodes() throws Exception {
    Map<String, Object> event = event();
    event.put("odd-name", "kept");

    byte[] message = payloads.avro(event);

    Schema schema = Payloads.recordSchema("Event", event);
    GenericRecord read =
        new BinaryMessageDecoder<GenericRecord>(GenericData.get(), schema)
            .decode(ByteBuffer.wrap(message));
    assertThat(read.get("id")).isEqualTo(7L);
    assertThat(read.get("name").toString()).isEqualTo("Ana, \"la\" grande");
    assertThat(read.get("price")).isEqualTo(12.5);
    assertThat(read.get("paid")).isEqualTo(true);
    assertThat(((List<?>) read.get("tags")).stream().map(Object::toString))
        .containsExactly("a", "b");
    assertThat(((GenericRecord) read.get("address")).get("city").toString()).isEqualTo("Lima");
    assertThat(read.get("note")).isNull();
    assertThat(read.get("odd_name").toString()).isEqualTo("kept");
  }

  @Test
  void compressesWithGzipAndNamesTheEncoding() throws Exception {
    byte[] body = "hola ".repeat(100).getBytes(StandardCharsets.UTF_8);

    byte[] zipped = Payloads.compress(body, DestinationCompression.GZIP);

    assertThat(zipped.length).isLessThan(body.length);
    try (GZIPInputStream in = new GZIPInputStream(new ByteArrayInputStream(zipped))) {
      assertThat(in.readAllBytes()).isEqualTo(body);
    }
    assertThat(Payloads.encoding(DestinationCompression.GZIP)).isEqualTo("gzip");
    assertThat(Payloads.encoding(DestinationCompression.ZSTD)).isEqualTo("zstd");
    assertThat(Payloads.encoding(DestinationCompression.NONE)).isNull();
    assertThat(Payloads.compress(body, DestinationCompression.NONE)).isSameAs(body);
  }

  @Test
  void writesInfluxLinesWithTypedFields() {
    Map<String, Object> event = new LinkedHashMap<>();
    event.put("temp", 21.5);
    event.put("count", 3);
    event.put("on", false);
    event.put("room", "sala 1");
    event.put("skip", null);

    assertThat(InfluxLines.of("sensor reading", List.of(event, Map.of()), 1000))
        .isEqualTo("sensor\\ reading temp=21.5,count=3i,on=false,room=\"sala 1\" 1000\n");
  }
}
