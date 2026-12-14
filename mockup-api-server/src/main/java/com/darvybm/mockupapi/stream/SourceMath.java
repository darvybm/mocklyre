package com.darvybm.mockupapi.stream;

import com.darvybm.mockupapi.dto.stream.StreamEmitter;
import com.darvybm.mockupapi.dto.stream.StreamSourceState;
import com.darvybm.mockupapi.dto.stream.StreamStateNext;
import com.darvybm.mockupapi.dto.stream.StreamStateValue;
import java.util.List;
import java.util.function.ToDoubleFunction;
import org.jspecify.annotations.Nullable;

/**
 * How a stream's sources start and move, as the app's stream-emitter.ts and stream-events.ts
 * compute them: the same seeds give the same starts, waves and states, so what the app previews is
 * what the server sends.
 */
final class SourceMath {

  /** The app's preview covers two hours, a point every two minutes; drift moves at that step. */
  static final double STEP_MINUTES = 2;

  private SourceMath() {}

  /** The seed a source's draw comes from: its number and the emitter's seed, spread far apart. */
  static double sourceSeed(int index, int seed) {
    return (seed + 1.0) * 1_000_003 + index * 104_729.0;
  }

  static double round(double value, int decimals) {
    double factor = Math.pow(10, Math.clamp(decimals, 0, 6));
    return Math.floor(value * factor + 0.5) / factor;
  }

  /** Where a live value starts for a source: set by hand, or drawn in its start range. */
  static double startOf(StreamStateValue value, double seed, @Nullable Object pinned) {
    if (pinned instanceof Number number && Double.isFinite(number.doubleValue())) {
      return number.doubleValue();
    }
    Seeded random = new Seeded(seed * 7919 + value.name().length() * 31.0);
    double min = value.startsOwn() ? value.startMin() : value.floor();
    double max = value.startsOwn() ? value.startMax() : value.ceiling();
    return round(min + random.next() * (max - min), value.decimals());
  }

  /**
   * A live value of one source over time, from the minute its stream started: the same wave, walk
   * or slope the app's stateSeries draws, carried on past the preview's two hours.
   */
  static final class Level {

    private final StreamStateValue value;
    private final double start;
    private final double phase;
    private final Seeded random;

    /** DRIFT: the step reached and the levels at it and at the next one. */
    private long step;

    private double here;
    private double ahead;

    Level(StreamStateValue value, double seed, @Nullable Object pinned) {
      this.value = value;
      this.random = new Seeded(seed * 7919 + value.name().length() * 31.0 + 17);
      this.start = startOf(value, seed, pinned);
      this.phase = random.next() * Math.PI * 2;
      this.here = start;
      this.ahead =
          value.change() == com.darvybm.mockupapi.model.enums.StreamStateChange.DRIFT
              ? drifted(start)
              : start;
    }

    double start() {
      return start;
    }

    /** The value at a minute from the start, rounded to its decimals. */
    double at(double minutes) {
      double hours = minutes / 60;
      double level =
          switch (value.change()) {
            case WAVE ->
                start
                    + value.amount()
                        * Math.sin(
                            minutes / Math.max(value.periodMinutes(), 1) * Math.PI * 2 + phase);
            case DRIFT -> drift(minutes);
            case DOWN -> start - value.amount() * hours;
            case UP -> start + value.amount() * hours;
            case CYCLE -> {
              double span = Math.max(value.ceiling() - value.floor(), 1e-9);
              double offset = (start - value.floor() + value.amount() * hours) % span;
              yield value.floor() + (offset + span) % span;
            }
            case STEADY -> start;
          };
      return round(clamp(level), value.decimals());
    }

    /** A walk by steps of two minutes, between which it moves in a straight line. */
    private double drift(double minutes) {
      long target = (long) Math.floor(Math.max(minutes, 0) / STEP_MINUTES);
      while (step < target) {
        here = ahead;
        ahead = drifted(here);
        step++;
      }
      double within = (Math.max(minutes, 0) - step * STEP_MINUTES) / STEP_MINUTES;
      return here + (ahead - here) * Math.clamp(within, 0, 1);
    }

    private double drifted(double from) {
      return clamp(from + (random.next() - 0.5) * 2 * value.amount() * STEP_MINUTES);
    }

    private double clamp(double level) {
      return Math.min(value.ceiling(), Math.max(value.floor(), level));
    }
  }

  /** Picks one item by weight with a number from 0 to 1, as the app's pickByWeight. */
  static <T> @Nullable T pickByWeight(List<T> items, ToDoubleFunction<T> weightOf, double random) {
    double total = 0;
    for (T item : items) {
      total += Math.max(weightOf.applyAsDouble(item), 0);
    }
    double left = random * total;
    for (T item : items) {
      left -= Math.max(weightOf.applyAsDouble(item), 0);
      if (left < 0) {
        return item;
      }
    }
    return items.isEmpty() ? null : items.getLast();
  }

  /**
   * The states a source goes through: it starts in one by the shares, stays a drawn while and moves
   * on by the weights, from the same seed as the app's stateAt, so both tell the same story.
   */
  static final class Story {

    private final List<StreamSourceState> states;
    private final Seeded random;
    private StreamSourceState current;

    /** Minute it entered the current state, and how long it stays. */
    private double since;

    private double stay;

    Story(StreamEmitter emitter, int index) {
      this.states = emitter.states();
      this.random = new Seeded(sourceSeed(index, emitter.seed()) + 7);
      StreamSourceState first =
          pickByWeight(states, StreamSourceState::startPercent, random.next());
      this.current = first == null ? states.getFirst() : first;
      this.since = 0;
      this.stay = drawStay(current);
    }

    StreamSourceState current() {
      return current;
    }

    /**
     * Moves on to the state the source is in at this minute; returns the states left and entered on
     * the way, oldest first, so their notices can be sent.
     */
    List<StreamSourceState[]> advance(double minutes) {
      List<StreamSourceState[]> changes = new java.util.ArrayList<>();
      for (int guard = 0; guard < 10_000; guard++) {
        if (current.next().isEmpty() || minutes - since < stay) {
          break;
        }
        since += stay;
        StreamStateNext next = pickByWeight(current.next(), StreamStateNext::weight, random.next());
        StreamSourceState entered = next == null ? current : named(next.to());
        changes.add(new StreamSourceState[] {current, entered});
        current = entered;
        stay = drawStay(current);
      }
      return changes;
    }

    /** Puts the source in a state now; it stays a drawn while, as on entering it on its own. */
    StreamSourceState[] force(String name, double minutes) {
      StreamSourceState left = current;
      current = named(name);
      since = minutes;
      stay = drawStay(current);
      return new StreamSourceState[] {left, current};
    }

    private StreamSourceState named(String name) {
      for (StreamSourceState state : states) {
        if (state.name().equals(name)) {
          return state;
        }
      }
      return current;
    }

    private double drawStay(StreamSourceState state) {
      double min = Math.max(state.minMinutes(), 1);
      return min + random.next() * Math.max(state.maxMinutes() - min, 0);
    }
  }

  /** The state a source is in at a minute, as the app's stateAt; null without states. */
  static @Nullable StreamSourceState stateAt(StreamEmitter emitter, int index, double minutes) {
    if (emitter.states().isEmpty()) {
      return null;
    }
    Story story = new Story(emitter, index);
    story.advance(minutes);
    return story.current();
  }
}
