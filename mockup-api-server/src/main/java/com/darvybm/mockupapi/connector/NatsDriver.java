package com.darvybm.mockupapi.connector;

import static com.darvybm.mockupapi.connector.ConnectorField.TOKEN;
import static com.darvybm.mockupapi.connector.ConnectorField.URL;

import com.darvybm.mockupapi.model.enums.DestinationFormat;
import io.nats.client.AuthenticationException;
import io.nats.client.Connection;
import io.nats.client.Nats;
import io.nats.client.Options;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import org.springframework.stereotype.Component;

/** NATS: each event is published to the subject; a flush makes sure the server has them. */
@Component
public class NatsDriver implements ConnectorDriver {

  private final Payloads payloads;
  private final Network network;

  public NatsDriver(Payloads payloads, Network network) {
    this.payloads = payloads;
    this.network = network;
  }

  @Override
  public ConnectorKind.Driver driver() {
    return ConnectorKind.Driver.NATS;
  }

  @Override
  public String test(ConnectionConfig config, Duration timeout) throws Exception {
    try (Connection connection = connect(config, timeout)) {
      connection.flush(timeout);
      return "Connected to NATS " + connection.getServerInfo().getVersion();
    }
  }

  @Override
  public Sink open(ConnectionConfig config, Duration timeout) throws Exception {
    Connection connection = connect(config, timeout);
    return new Sink() {
      @Override
      public void send(Outgoing outgoing) throws Exception {
        for (Outgoing.Item item : outgoing.items()) {
          connection.publish(
              outgoing.target(),
              outgoing.format() == DestinationFormat.AVRO
                  ? payloads.message(item.event(), DestinationFormat.AVRO)
                  : item.json().getBytes(StandardCharsets.UTF_8));
        }
        connection.flush(timeout);
      }

      @Override
      public void close() {
        try {
          connection.close();
        } catch (InterruptedException e) {
          Thread.currentThread().interrupt();
        }
      }
    };
  }

  private Connection connect(ConnectionConfig config, Duration timeout) throws Exception {
    String url = config.required(URL);
    network.checkUrl(url.contains("://") ? url : "nats://" + url);
    Options.Builder options =
        Options.builder()
            .server(url)
            .connectionName("mockeus")
            .connectionTimeout(timeout)
            .maxReconnects(0)
            .noReconnect();
    String token = config.text(TOKEN);
    if (token != null) {
      options.token(token.toCharArray());
    }
    try {
      return Nats.connect(options.build());
    } catch (AuthenticationException e) {
      throw new ConnectorException("Authentication failed: the token was rejected", e);
    } catch (java.io.IOException e) {
      throw new ConnectorException(
          "Could not reach " + url + ": " + ConnectorException.describe(e), e);
    }
  }
}
