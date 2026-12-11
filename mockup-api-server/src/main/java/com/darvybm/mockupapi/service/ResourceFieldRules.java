package com.darvybm.mockupapi.service;

import com.darvybm.mockupapi.datagen.RecordGenerator;
import com.darvybm.mockupapi.dto.request.ResourceFieldDto;
import com.darvybm.mockupapi.exception.InvalidField;
import com.darvybm.mockupapi.model.enums.FieldType;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/** Rules on a resource's fields that span several of them, at any depth. */
final class ResourceFieldRules {

  /** A record's own fields, an object's inside it, and one more level. */
  static final int MAX_DEPTH = 3;

  /** What a field may be called: what a JSON key and most languages' identifiers allow. */
  static final Pattern FIELD_NAME = Pattern.compile("^[A-Za-z_][A-Za-z0-9_]*$");

  private ResourceFieldRules() {}

  static List<InvalidField> problems(List<ResourceFieldDto> fields) {
    List<InvalidField> problems = new ArrayList<>();
    check(fields, "fields", problems);
    if (depthOf(fields) > MAX_DEPTH) {
      problems.add(new InvalidField("fields", "at most " + MAX_DEPTH + " levels of fields"));
    }
    return problems;
  }

  /** How many levels of fields there are: 1 when none of them holds fields. */
  static int depthOf(List<ResourceFieldDto> fields) {
    int deepest = 0;
    for (ResourceFieldDto field : fields) {
      List<ResourceFieldDto> children = field.children();
      if (children != null) {
        deepest = Math.max(deepest, depthOf(children));
      }
    }
    return 1 + deepest;
  }

  private static void check(List<ResourceFieldDto> fields, String path, List<InvalidField> out) {
    Set<String> names = new HashSet<>();
    for (int i = 0; i < fields.size(); i++) {
      ResourceFieldDto field = fields.get(i);
      String at = path + "[" + i + "]";
      if (!FIELD_NAME.matcher(field.name()).matches()) {
        out.add(
            new InvalidField(
                at + ".name",
                "must be letters, digits and underscores, not starting with a digit"));
      } else if (!names.add(field.name())) {
        out.add(new InvalidField(at + ".name", "field names must be unique"));
      }
      if (!RecordGenerator.isKnown(field.generator())) {
        out.add(new InvalidField(at + ".generator", "must be a known generator"));
      }
      if (field.references() != null && !field.type().canIdentify()) {
        out.add(
            new InvalidField(at + ".references", "only INTEGER, UUID and STRING fields can point"));
      }
      if (field.type() == FieldType.OBJECT && field.fields() != null) {
        check(field.fields(), at + ".fields", out);
      }
      if (field.type() == FieldType.ARRAY && field.items() != null) {
        ResourceFieldDto item = field.items();
        if (!RecordGenerator.isKnown(item.generator())) {
          out.add(new InvalidField(at + ".items.generator", "must be a known generator"));
        }
        if (item.references() != null && !item.type().canIdentify()) {
          out.add(
              new InvalidField(
                  at + ".items.references", "only INTEGER, UUID and STRING items can point"));
        }
        if (item.type() == FieldType.OBJECT && item.fields() != null) {
          check(item.fields(), at + ".items.fields", out);
        }
      }
    }
  }
}
