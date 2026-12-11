package com.darvybm.mockupapi.dto.stream;

import com.darvybm.mockupapi.dto.request.ResourceFieldDto;
import java.util.List;

/**
 * An event sent at a moment besides the regular ones, such as "order.delivered": the common fields,
 * its name in the type field, and fields of its own.
 */
public record StreamNotice(
    String name, List<ResourceFieldDto> fields, StreamNoticeTrigger trigger) {

  public StreamNotice {
    fields = fields == null ? List.of() : List.copyOf(fields);
  }
}
