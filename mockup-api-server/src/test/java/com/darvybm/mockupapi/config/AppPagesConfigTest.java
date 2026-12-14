package com.darvybm.mockupapi.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.darvybm.mockupapi.config.AppPagesConfig.AppResolver;
import org.junit.jupiter.api.Test;

class AppPagesConfigTest {

  @Test
  void routesOfTheAppGetItsIndexButServerPathsAndFilesDoNot() {
    assertThat(AppResolver.isAppRoute("")).isTrue();
    assertThat(AppResolver.isAppRoute("app/projects/42/resources")).isTrue();
    assertThat(AppResolver.isAppRoute("login")).isTrue();

    assertThat(AppResolver.isAppRoute("api/projects")).isFalse();
    assertThat(AppResolver.isAppRoute("m/abc/books")).isFalse();
    assertThat(AppResolver.isAppRoute("v3/api-docs")).isFalse();
    assertThat(AppResolver.isAppRoute("swagger-ui/index.html")).isFalse();
    assertThat(AppResolver.isAppRoute("assets/missing.js")).isFalse();
  }
}
