package com.darvybm.mocklyre.service;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.darvybm.mocklyre.engine.EngineResponse;
import com.darvybm.mocklyre.engine.IncomingRequest;
import com.darvybm.mocklyre.engine.MockRequestHandledEvent;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;

class RequestLogRecorderTest {

  private final RequestLogService inspector = mock(RequestLogService.class);
  private final RequestHours hours = mock(RequestHours.class);
  private final EndpointUsageStore usage = mock(EndpointUsageStore.class);
  private final RequestLogRecorder recorder = new RequestLogRecorder(inspector, hours, usage);

  private static MockRequestHandledEvent request(UUID projectId) {
    return new MockRequestHandledEvent(
        projectId,
        null,
        null,
        null,
        null,
        List.of(),
        "GET",
        "/",
        200,
        1,
        Instant.EPOCH,
        new IncomingRequest("GET", "/", new HttpHeaders(), Map.of(), null),
        new EngineResponse(200, new HttpHeaders(), new byte[0]));
  }

  @Test
  void aFailureNeverReachesTheMock() {
    MockRequestHandledEvent event = request(UUID.randomUUID());
    doThrow(new IllegalStateException("broken")).when(inspector).record(any());

    assertThatCode(() -> recorder.onRequestHandled(event)).doesNotThrowAnyException();

    verify(hours).count(event);
    verify(usage).count(event);
  }

  @Test
  void leavesOutRequestsToNoProject() {
    recorder.onRequestHandled(request(null));
    verifyNoInteractions(inspector, hours, usage);
  }
}
