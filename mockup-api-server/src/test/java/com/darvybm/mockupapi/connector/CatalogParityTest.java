package com.darvybm.mockupapi.connector;

import static org.assertj.core.api.Assertions.assertThat;

import com.darvybm.mockupapi.model.enums.DestinationFormat;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/**
 * The server's catalog of services lists the same services, fields and formats as the app's
 * (mockup-api-app/src/features/connectors/catalog.ts), which draws the screens.
 */
class CatalogParityTest {

  private static final Path APP_CATALOG =
      Path.of("../mockup-api-app/src/features/connectors/catalog.ts");

  private static List<String> strings(String list) {
    List<String> found = new ArrayList<>();
    Matcher matcher = Pattern.compile("\"([^\"]+)\"").matcher(list);
    while (matcher.find()) {
      found.add(matcher.group(1));
    }
    return found;
  }

  @Test
  void listsTheServicesTheAppShows() throws Exception {
    String source = Files.readString(APP_CATALOG);
    Map<String, List<String>> constants = new LinkedHashMap<>();
    Matcher constant =
        Pattern.compile("const (\\w+): readonly \\w+\\[] = \\[([^\\]]*)\\];", Pattern.DOTALL)
            .matcher(source);
    while (constant.find()) {
      constants.put(constant.group(1), strings(constant.group(2)));
    }
    Matcher entry =
        Pattern.compile(
                "kind: \"(\\w+)\".*?fields: (\\w+|\\[[^\\]]*\\]).*?formats: (\\w+|\\[[^\\]]*\\])"
                    + "(.*?)\\n  \\}",
                Pattern.DOTALL)
            .matcher(source);
    Set<String> appKinds = new TreeSet<>();
    while (entry.find()) {
      String kind = entry.group(1);
      appKinds.add(kind);
      ConnectorKind server = ConnectorKind.valueOf(kind);
      List<String> fields =
          entry.group(2).startsWith("[") ? strings(entry.group(2)) : constants.get(entry.group(2));
      List<String> formats =
          entry.group(3).startsWith("[") ? strings(entry.group(3)) : constants.get(entry.group(3));
      assertThat(server.fields().stream().map(ConnectorField::key).toList())
          .as("fields of %s", kind)
          .isEqualTo(fields);
      assertThat(server.formats().stream().map(DestinationFormat::name).collect(Collectors.toSet()))
          .as("formats of %s", kind)
          .isEqualTo(Set.copyOf(formats));
      assertThat(server.batched())
          .as("batched %s", kind)
          .isEqualTo(entry.group(4).contains("batched: true"));
    }
    assertThat(appKinds)
        .isEqualTo(
            Arrays.stream(ConnectorKind.values())
                .map(Enum::name)
                .collect(Collectors.toCollection(TreeSet::new)));
  }

  @Test
  void definesEachFieldTheSameWay() throws Exception {
    String source = Files.readString(APP_CATALOG);
    String fields =
        source.substring(
            source.indexOf("export const FIELDS"),
            source.indexOf("};", source.indexOf("export const FIELDS")));
    for (ConnectorField field : ConnectorField.values()) {
      Matcher spec =
          Pattern.compile("\\n  " + field.key() + ": \\{(.*?)\\},\\n", Pattern.DOTALL)
              .matcher(fields);
      assertThat(spec.find()).as("the app defines %s", field.key()).isTrue();
      String body = spec.group(1);
      assertThat(body.contains("secret: true"))
          .as("secret %s", field.key())
          .isEqualTo(field.secret());
      assertThat(body.contains("required: true"))
          .as("required %s", field.key())
          .isEqualTo(field.required());
      if (!field.options().isEmpty()) {
        Matcher options = Pattern.compile("options: \\[([^\\]]*)\\]").matcher(body);
        assertThat(options.find()).isTrue();
        assertThat(strings(options.group(1)))
            .as("options of %s", field.key())
            .isEqualTo(field.options());
      }
    }
  }
}
