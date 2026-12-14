package com.darvybm.mocklyre.dto.response;

import com.darvybm.mocklyre.model.enums.RuleOperator;
import com.darvybm.mocklyre.model.enums.RuleSource;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Output view of a response rule. */
public record ResponseRuleDto(
    UUID id, RuleSource source, String key, RuleOperator operator, @Nullable String value) {}
