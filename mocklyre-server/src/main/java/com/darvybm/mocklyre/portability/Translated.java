package com.darvybm.mocklyre.portability;

import com.darvybm.mocklyre.dto.response.PortableWarning;
import java.util.List;

/**
 * A document of another format (OpenAPI, Postman, cURL) as a Mocklyre one, with what had no place
 * in it.
 */
public record Translated(PortableDocument document, List<PortableWarning> warnings) {}
