package com.darvybm.mockupapi.stream;

import org.apache.tomcat.websocket.server.WsContextListener;
import org.springframework.boot.tomcat.servlet.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Starts Tomcat's WebSocket container, which streams on WEBSOCKET upgrade to by hand
 * (StreamFilter); nothing else here uses Spring's WebSocket support.
 */
@Configuration(proxyBeanMethods = false)
public class StreamSocketConfig {

  @Bean
  WebServerFactoryCustomizer<TomcatServletWebServerFactory> streamWebSockets() {
    return factory ->
        factory.addContextCustomizers(
            context -> context.addApplicationListener(WsContextListener.class.getName()));
  }
}
