package com.darvybm.mocklyre.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.darvybm.mocklyre.config.AppPagesConfig.AppResolver;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.context.annotation.AnnotatedBeanDefinitionReader;
import org.springframework.mock.web.MockServletContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.support.GenericWebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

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

  @Nested
  class Served {

    @TempDir Path app;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() throws IOException {
      Files.createDirectory(app.resolve("assets"));
      Files.writeString(app.resolve("index.html"), "<p>index</p>");
      Files.writeString(app.resolve("index.html.gz"), "index compressed");
      Files.writeString(app.resolve("assets/main-a1b2.js"), "let a = 1;");
      Files.writeString(app.resolve("assets/main-a1b2.js.gz"), "main compressed");
      Files.writeString(app.resolve("assets/tiny-c3d4.js"), "let b;");

      var context = new GenericWebApplicationContext(new MockServletContext());
      context.registerBean(AppPagesConfig.class, () -> new AppPagesConfig(app.toUri().toString()));
      new AnnotatedBeanDefinitionReader(context).register(WebMvc.class);
      context.refresh();
      mockMvc = MockMvcBuilders.webAppContextSetup(context).build();
    }

    @Test
    void sendsTheCompressedCopyToWhoeverAcceptsIt() throws Exception {
      mockMvc
          .perform(get("/assets/main-a1b2.js").header("Accept-Encoding", "gzip, deflate, br"))
          .andExpect(content().string("main compressed"))
          .andExpect(header().string("Content-Encoding", "gzip"))
          .andExpect(header().string("Vary", "Accept-Encoding"))
          .andExpect(content().contentTypeCompatibleWith("text/javascript"));
      mockMvc
          .perform(get("/assets/main-a1b2.js"))
          .andExpect(content().string("let a = 1;"))
          .andExpect(header().doesNotExist("Content-Encoding"));
      mockMvc
          .perform(get("/assets/tiny-c3d4.js").header("Accept-Encoding", "gzip"))
          .andExpect(content().string("let b;"))
          .andExpect(header().doesNotExist("Content-Encoding"));
      mockMvc
          .perform(get("/app/projects/42").header("Accept-Encoding", "gzip"))
          .andExpect(content().string("index compressed"))
          .andExpect(content().contentTypeCompatibleWith("text/html"));
    }

    @Test
    void filesWithAHashInTheirNameAreKeptForGood() throws Exception {
      mockMvc
          .perform(get("/assets/main-a1b2.js"))
          .andExpect(header().string("Cache-Control", "max-age=31536000, public, immutable"));
      mockMvc
          .perform(get("/assets/missing.js"))
          .andExpect(status().isNotFound())
          .andExpect(header().doesNotExist("Cache-Control"));
    }

    @Test
    void theIndexIsAskedForEachTimeAndSentWhenItChanged() throws Exception {
      String etag =
          mockMvc
              .perform(get("/app"))
              .andExpect(header().string("Cache-Control", "no-cache"))
              .andExpect(header().doesNotExist("Last-Modified"))
              .andReturn()
              .getResponse()
              .getHeader("ETag");
      assertThat(etag).isNotNull();
      mockMvc
          .perform(get("/login").header("If-None-Match", etag))
          .andExpect(status().isNotModified());
      mockMvc
          .perform(get("/login").header("If-None-Match", etag).header("Accept-Encoding", "gzip"))
          .andExpect(status().isOk());

      Files.writeString(app.resolve("index.html"), "<p>other</p>");
      mockMvc
          .perform(get("/login").header("If-None-Match", etag))
          .andExpect(status().isOk())
          .andExpect(content().string("<p>other</p>"));
    }
  }

  @EnableWebMvc
  static class WebMvc {}
}
