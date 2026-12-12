package com.darvybm.mockupapi.connector;

import java.time.Duration;

/** Talks to the services of one ConnectorKind.Driver. */
public interface ConnectorDriver {

  ConnectorKind.Driver driver();

  /**
   * Reaches the service with the connection's settings and proves they work.
   *
   * @return what worked, such as "Connected to 3 brokers"
   * @throws ConnectorException, or any other exception, when it does not work
   */
  String test(ConnectionConfig config, Duration timeout) throws Exception;

  /** Opens a way to send; kept open while destinations use the connection. */
  Sink open(ConnectionConfig config, Duration timeout) throws Exception;

  /** An open way to a service. */
  interface Sink extends AutoCloseable {

    /** Sends a group, or throws why it could not. */
    void send(Outgoing outgoing) throws Exception;

    @Override
    void close();
  }
}
