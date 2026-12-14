package com.darvybm.mocklyre.config;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.util.DigestUtils;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.servlet.resource.EncodedResourceResolver;
import org.springframework.web.servlet.resource.PathResourceResolver;

/**
 * Serves the web app when it is packaged inside the server (in {@code static/}), so one process
 * answers the app, its API and the mocks. A path the app routes itself, such as {@code
 * /app/projects/42}, gets the app's {@code index.html}; the server's own paths never do, so they
 * keep their own not-found answers. Without a packaged app nothing changes.
 *
 * <p>Files are sent as they were compressed when the app was built ({@code pnpm compress}), to
 * whoever accepts it: the server compresses nothing while it answers, and the mocks, which do not
 * pass through here, answer exactly the bytes they are told to.
 */
@Configuration
public class AppPagesConfig implements WebMvcConfigurer {

  static final String LOCATION = "classpath:/static/";
  static final String INDEX = "index.html";

  /** Paths the server answers itself, which never fall back to the app. */
  static final List<String> SERVER_PATHS =
      List.of("api/", "m/", "v3/", "swagger-ui", "actuator/", "error");

  private final String location;

  public AppPagesConfig() {
    this(LOCATION);
  }

  AppPagesConfig(String location) {
    this.location = location;
  }

  @Override
  public void addResourceHandlers(ResourceHandlerRegistry registry) {
    // Their names carry a hash of what they hold: a file that changes is another file, so
    // browsers keep them for good.
    registry
        .addResourceHandler("/assets/**")
        .addResourceLocations(location + "assets/")
        .setCacheControl(CacheControl.maxAge(Duration.ofDays(365)).cachePublic().immutable())
        .setUseLastModified(false)
        .resourceChain(true)
        .addResolver(new EncodedResourceResolver())
        .addResolver(new PathResourceResolver());
    // The rest keep their name from one version to the next: browsers ask each time, and are sent
    // them again only when they changed. Not by date, which is the same in every jar. Nor are the
    // resolved paths kept: any path is a route of the app, so there is no end to them.
    registry
        .addResourceHandler("/**")
        .addResourceLocations(location)
        .setCacheControl(CacheControl.noCache())
        .setUseLastModified(false)
        .setEtagGenerator(AppPagesConfig::etag)
        .resourceChain(false)
        .addResolver(new EncodedResourceResolver())
        .addResolver(new AppResolver());
  }

  /** A hash of what is sent, so each version of a file, compressed or not, has its own. */
  private static String etag(Resource resource) {
    try {
      return DigestUtils.md5DigestAsHex(resource.getContentAsByteArray());
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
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
