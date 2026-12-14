package com.darvybm.mocklyre.dto.response;

/** A collection of p-endpoints: its name and how many it groups. */
public record EndpointCollectionResponse(String name, long endpointCount) {}
