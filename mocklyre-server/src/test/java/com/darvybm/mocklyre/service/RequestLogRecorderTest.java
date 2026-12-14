package com.darvybm.mocklyre.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;

import com.darvybm.mocklyre.engine.EngineResponse;
import com.darvybm.mocklyre.engine.IncomingRequest;
import com.darvybm.mocklyre.engine.MockRequestHandledEvent;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;

/** Recording never takes all of the database, nor all of the memory, and loses nothing. */
class RequestLogRecorderTest {

  private static final MockRequestHandledEvent REQUEST =
      new MockRequestHandledEvent(
          UUID.randomUUID(),
          null,
          null,
          null,
          "GET",
          "/",
          200,
          1,
          Instant.EPOCH,
          new IncomingRequest("GET", "/", new HttpHeaders(), Map.of(), null),
          new EngineResponse(200, new HttpHeaders(), new byte[0]));

  @Test
  void aBurstWaitsForItsTurn() throws Exception {
    CountDownLatch database = new CountDownLatch(1);
    AtomicInteger saving = new AtomicInteger();
    AtomicInteger saved = new AtomicInteger();
    RequestLogService service = mock(RequestLogService.class);
    doAnswer(
            call -> {
              saving.incrementAndGet();
              database.await();
              saving.decrementAndGet();
              return saved.incrementAndGet();
            })
        .when(service)
        .record(any());
    RequestLogRecorder recorder =
        new RequestLogRecorder(
            service, mock(RequestLogSweeper.class), mock(RequestHours.class), true);

    // The database does not answer, and the mocks go on while there is room.
    for (int i = 0; i < RequestLogRecorder.MAX_WAITING; i++) {
      recorder.onRequestHandled(REQUEST);
    }
    Awaitility.await().until(() -> saving.get() == RequestLogRecorder.SAVED_AT_ONCE);
    Thread late = Thread.ofVirtual().start(() -> recorder.onRequestHandled(REQUEST));
    assertThat(late.join(Duration.ofMillis(200))).isFalse();
    assertThat(saving).hasValue(RequestLogRecorder.SAVED_AT_ONCE);

    database.countDown();
    assertThat(late.join(Duration.ofSeconds(5))).isTrue();
    recorder.finish();
    assertThat(saved).hasValue(RequestLogRecorder.MAX_WAITING + 1);
  }
}
