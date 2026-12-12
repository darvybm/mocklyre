package com.darvybm.mockupapi.config;

import java.io.IOException;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.Resource;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.servlet.resource.PathResourceResolver;

/**
 * Serves the web app when it is packaged inside the server (in {@code static/}), so one process
 * answers the app, its API and the mocks. A path the app routes itself, such as {@code
 * /app/projects/42}, gets the app's {@code index.html}; the server's own paths never do, so they
 * keep their own not-found answers. Without a packaged app nothing changes.
 */
@Configuration
public class AppPagesConfig implements WebMvcConfigurer {

  static final String LOCATION = "classpath:/static/";
  static final String INDEX = "index.html";

  /** Paths the server answers itself, which never fall back to the app. */
  static final List<String> SERVER_PATHS =
      List.of("api/", "m/", "v3/", "swagger-ui", "actuator/", "error");

  @Override
  public void addResourceHandlers(ResourceHandlerRegistry registry) {
    registry
        .addResourceHandler("/**")
        .addResourceLocations(LOCATION)
        .resourceChain(true)
        .addResolver(new AppResolver());
  }

  /** Finds a file of the app, or its index for a route of the app. */
  static class AppResolver extends PathResourceResolver {

    @Override
    protected @Nullable Resource getResource(String path, Resource location) throws IOException {
      Resource file = location.createRelative(path);
      if (!path.isEmpty() && file.isReadable() && file.exists()) {
        return file;
      }
      if (!isAppRoute(path)) {
        return null;
      }
      Resource index = location.createRelative(INDEX);
      return index.isReadable() && index.exists() ? index : null;
    }

    static boolean isAppRoute(String path) {
      if (SERVER_PATHS.stream().anyMatch(path::startsWith)) {
        return false;
      }
      String last = path.substring(path.lastIndexOf('/') + 1);
      return !last.contains(".");
    }
  }
}
