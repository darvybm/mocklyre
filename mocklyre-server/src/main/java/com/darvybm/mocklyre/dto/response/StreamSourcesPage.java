package com.darvybm.mocklyre.dto.response;

import java.util.List;

public record StreamSourcesPage(List<StreamSourceRow> content, int totalElements) {}
