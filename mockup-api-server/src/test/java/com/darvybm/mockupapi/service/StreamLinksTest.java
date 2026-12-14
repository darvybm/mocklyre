package com.darvybm.mockupapi.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class StreamLinksTest {

  @Test
  void aStreamOwnsItsPathAndItsControlEndpoints() {
    assertThat(StreamLinks.owns("/sensors", "/sensors")).isTrue();
    assertThat(StreamLinks.owns("/sensors", "/sensors/_control")).isTrue();
    assertThat(StreamLinks.owns("/sensors", "/sensors/_control/sources/{id}/state")).isTrue();

    assertThat(StreamLinks.owns("/sensors", "/sensors/{id}")).isFalse();
    assertThat(StreamLinks.owns("/sensors", "/sensors/_controls")).isFalse();
    assertThat(StreamLinks.owns("/sensors", "/sensors-old")).isFalse();
    assertThat(StreamLinks.owns("/sensors", "/{kind}")).isFalse();
    assertThat(StreamLinks.owns("/sensors/live", "/sensors")).isFalse();
  }
}
