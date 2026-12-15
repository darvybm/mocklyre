package com.darvybm.mocklyre.service;

import com.darvybm.mocklyre.datagen.RecordGenerator;
import com.darvybm.mocklyre.dto.request.ResourceFieldDto;
import com.darvybm.mocklyre.exception.InvalidField;
import com.darvybm.mocklyre.model.enums.FieldType;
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

  private static final String MANUAL_PLACES =
      "manual is for fields of a resource that are not objects nor inside a list";

  private ResourceFieldRules() {}

  /** Problems of fields whose values are always made up, as a stream's. */
  static List<InvalidField> problems(List<ResourceFieldDto> fields) {
    return problems(fields, false);
  }

  /**
   * The same.
   *
   * @param manual whether a person may type a field's values, as in a resource's records
   */
  static List<InvalidField> problems(List<ResourceFieldDto> fields, boolean manual) {
    List<InvalidField> problems = new ArrayList<>();
    check(fields, "fields", manual, problems);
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

  private static void check(
      List<ResourceFieldDto> fields, String path, boolean manual, List<InvalidField> out) {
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
      } else if (RecordGenerator.isManual(field) && (!manual || field.type() == FieldType.OBJECT)) {
        out.add(new InvalidField(at + ".generator", MANUAL_PLACES));
      }
      if (field.references() != null && !field.type().canIdentify()) {
        out.add(
            new InvalidField(at + ".references", "only INTEGER, UUID and STRING fields can point"));
      }
      if (field.type() == FieldType.OBJECT && field.fields() != null) {
        check(field.fields(), at + ".fields", manual, out);
      }
      if (field.type() == FieldType.ARRAY && field.items() != null) {
        ResourceFieldDto item = field.items();
        if (!RecordGenerator.isKnown(item.generator())) {
          out.add(new InvalidField(at + ".items.generator", "must be a known generator"));
        } else if (RecordGenerator.isManual(item)) {
          out.add(new InvalidField(at + ".items.generator", MANUAL_PLACES));
        }
        if (item.references() != null && !item.type().canIdentify()) {
          out.add(
              new InvalidField(
                  at + ".items.references", "only INTEGER, UUID and STRING items can point"));
        }
        if (item.type() == FieldType.OBJECT && item.fields() != null) {
          check(item.fields(), at + ".items.fields", false, out);
        }
      }
    }
  }
}
