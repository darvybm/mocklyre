package com.darvybm.mockupapi.controller.engine;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import org.apache.catalina.connector.Request;
import org.apache.catalina.connector.Response;
import org.apache.catalina.valves.ValveBase;
import org.apache.coyote.ActionCode;
import org.springframework.boot.tomcat.servlet.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Closes the connection of mock requests that a scenario without connection answers, so the client
 * sees a network error instead of a status. The servlet only marks the request; this valve of
 * Tomcat closes the socket before anything is written.
 */
@Configuration(proxyBeanMethods = false)
public class DroppedConnections {

  static final String ATTRIBUTE = DroppedConnections.class.getName() + ".drop";

  /** Marks a request whose connection closes without an answer. */
  static void drop(HttpServletRequest request) {
    request.setAttribute(ATTRIBUTE, Boolean.TRUE);
  }

  @Bean
  WebServerFactoryCustomizer<TomcatServletWebServerFactory> droppedConnectionValve() {
    return factory -> factory.addContextValves(new DropValve());
  }

  static final class DropValve extends ValveBase {

    DropValve() {
      super(true);
    }

    @Override
    public void invoke(Request request, Response response) throws IOException, ServletException {
      getNext().invoke(request, response);
      if (request.getAttribute(ATTRIBUTE) != null) {
        response.getCoyoteResponse().action(ActionCode.CLOSE_NOW, null);
      }
    }
  }
}
