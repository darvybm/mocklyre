package com.darvybm.mockupapi.dto.response;

import java.util.List;

public record StreamSourcesPage(List<StreamSourceRow> content, int totalElements) {}
