package com.darvybm.mockupapi.stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.darvybm.mockupapi.dto.stream.StreamEmitter;
import com.darvybm.mockupapi.dto.stream.StreamSourceState;
import com.darvybm.mockupapi.dto.stream.StreamStateNext;
import com.darvybm.mockupapi.dto.stream.StreamStateValue;
import com.darvybm.mockupapi.model.enums.StreamStateChange;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** The server must draw what the app's previews draw: values below come from the app's code. */
class SourceMathTest {

  @Test
  void seededMatchesTheAppsMulberry32() {
    assertSequence(0, 0.26642920868471265, 0.0003297457005828619, 0.2232720274478197);
    assertSequence(42, 0.6011037519201636, 0.44829055899754167, 0.8524657934904099);
    assertSequence(3523654, 0.9132022813428193, 0.8421978810802102, 0.21191182010807097);
    // Past 32 bits, as sourceSeed * 7919 gets: JavaScript wraps it with ToInt32.
    assertSequence(17005923000748.0, 0.7153081723954529, 0.9546629842370749, 0.15693787811324);
  }

  private static void assertSequence(double seed, double... expected) {
    Seeded random = new Seeded(seed);
    for (double value : expected) {
      assertThat(random.next()).isCloseTo(value, within(1e-15));
    }
  }

  @Test
  void sourceSeedAndStartMatchTheApp() {
    assertThat(SourceMath.sourceSeed(0, 0)).isEqualTo(1000003);
    assertThat(SourceMath.sourceSeed(7, 12345)).isEqualTo(12346770141.0);
    StreamStateValue temp =
        new StreamStateValue("temp", 18.0, 26.0, StreamStateChange.STEADY, 0, 60, -10, 50, 1, null);
    assertThat(SourceMath.startOf(temp, SourceMath.sourceSeed(3, 9), null)).isEqualTo(23.5);
    assertThat(SourceMath.startOf(temp, SourceMath.sourceSeed(3, 9), 30)).isEqualTo(30);
  }

  @Test
  void aSourceMovesThroughItsStatesTheSameWayEachTime() {
    StreamSourceState on =
        new StreamSourceState(
            "on", 100, 1, 2, List.of(new StreamStateNext("off", 1)), false, List.of());
    StreamSourceState off =
        new StreamSourceState(
            "off", 0, 1, 2, List.of(new StreamStateNext("on", 1)), true, List.of());
    StreamEmitter emitter =
        new StreamEmitter(
            true, "Sensor", null, "s-", List.of(), List.of(), List.of(on, off), 4, Map.of());
    assertThat(SourceMath.stateAt(emitter, 0, 0).name()).isEqualTo("on");
    assertThat(SourceMath.stateAt(emitter, 0, 1.5).name())
        .isEqualTo(SourceMath.stateAt(emitter, 0, 1.5).name());
    // Between 1 and 2 minutes in each, so after 2 it has left "on" at least once.
    SourceMath.Story story = new SourceMath.Story(emitter, 0);
    assertThat(story.advance(2.01)).isNotEmpty();
  }
}
