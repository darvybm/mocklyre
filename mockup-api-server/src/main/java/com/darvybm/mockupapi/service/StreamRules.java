package com.darvybm.mockupapi.service;

import com.darvybm.mockupapi.dto.request.ResourceFieldDto;
import com.darvybm.mockupapi.dto.stream.StreamChaos;
import com.darvybm.mockupapi.dto.stream.StreamEmitter;
import com.darvybm.mockupapi.dto.stream.StreamNotice;
import com.darvybm.mockupapi.dto.stream.StreamNoticeTrigger;
import com.darvybm.mockupapi.dto.stream.StreamRhythm;
import com.darvybm.mockupapi.dto.stream.StreamSourceState;
import com.darvybm.mockupapi.dto.stream.StreamStateHold;
import com.darvybm.mockupapi.dto.stream.StreamStateNext;
import com.darvybm.mockupapi.dto.stream.StreamStateValue;
import com.darvybm.mockupapi.dto.stream.StreamStop;
import com.darvybm.mockupapi.exception.InvalidField;
import com.darvybm.mockupapi.model.enums.StreamChaosKind;
import com.darvybm.mockupapi.model.enums.StreamRateScope;
import com.darvybm.mockupapi.model.enums.StreamRhythmMode;
import com.darvybm.mockupapi.model.enums.StreamStateChange;
import com.darvybm.mockupapi.model.enums.StreamStopKind;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * What a stream's definition must be to be saved, as the app checks it before sending (its
 * stream-emitter.ts, stream-events.ts, stream-rhythm.ts and stream-chaos.ts): each problem with the
 * path of what is wrong.
 */
final class StreamRules {

  static final int MAX_SOURCES = 1000;
  static final int MAX_STATES = 100;
  static final int MAX_PER_MINUTE = StreamRhythm.MAX_PER_MINUTE;
  static final int MAX_BURST_SECONDS = 3600;
  static final double MAX_PEAK_FACTOR = 20;
  static final long MAX_STOP_EVENTS = 10_000_000;
  static final int MAX_STOP_MINUTES = 1440;

  private static final Pattern NAME = Pattern.compile("^[A-Za-z_][A-Za-z0-9_]*$");
  private static final Pattern PREFIX = Pattern.compile("^[A-Za-z0-9_-]{0,24}$");
  private static final Pattern TYPE_NAME = Pattern.compile("^[A-Za-z0-9_.:-]{1,40}$");
  private static final Set<Integer> REJECT_STATUSES = Set.of(401, 429, 503);

  private StreamRules() {}

  /**
   * The source: its header, traits and live values while it is on; and its states, whose names the
   * fields and notices may use even while it is off.
   */
  static void emitter(StreamEmitter emitter, int count, List<InvalidField> out) {
    if (emitter.enabled()) {
      if (emitter.name().isBlank()) {
        out.add(new InvalidField("emitter.name", "must not be blank"));
      }
      if (!PREFIX.matcher(emitter.idPrefix()).matches()) {
        out.add(
            new InvalidField(
                "emitter.idPrefix", "must be up to 24 letters, digits, hyphens or underscores"));
      }
      if (count < 1 || count > MAX_SOURCES) {
        out.add(new InvalidField("entityCount", "must be between 1 and " + MAX_SOURCES));
      }
      out.addAll(prefixed("emitter.traits", ResourceFieldRules.problems(emitter.traits())));
      Set<String> traits = new HashSet<>();
      emitter.traits().forEach(trait -> traits.add(trait.name().strip()));
      Set<String> seen = new HashSet<>();
      for (int i = 0; i < emitter.state().size(); i++) {
        value(emitter.state().get(i), "emitter.state[" + i + "]", traits, seen, out);
      }
      states(emitter, out);
    }
  }

  private static void value(
      StreamStateValue value,
      String at,
      Set<String> traits,
      Set<String> seen,
      List<InvalidField> out) {
    String name = value.name().strip();
    if (!NAME.matcher(name).matches()) {
      out.add(new InvalidField(at + ".name", "must be letters, digits and underscores"));
    } else if (traits.contains(name) || !seen.add(name)) {
      out.add(new InvalidField(at + ".name", "is taken by another trait or live value"));
    }
    if (!Double.isFinite(value.floor())
        || !Double.isFinite(value.ceiling())
        || value.floor() >= value.ceiling()) {
      out.add(new InvalidField(at + ".ceiling", "must be above the floor"));
    }
    if (value.startsOwn()) {
      double min = value.startMin();
      double max = value.startMax();
      if (!(min <= max) || min < value.floor() || max > value.ceiling()) {
        out.add(new InvalidField(at + ".startMin", "must be a range within floor and ceiling"));
      }
    } else if (value.startMin() != null || value.startMax() != null) {
      out.add(new InvalidField(at + ".startMin", "give both ends of the start, or neither"));
    }
    if (value.change() != StreamStateChange.STEADY && !(value.amount() >= 0)) {
      out.add(new InvalidField(at + ".amount", "must not be negative"));
    }
    if (value.change() == StreamStateChange.WAVE && value.periodMinutes() < 1) {
      out.add(new InvalidField(at + ".periodMinutes", "must be at least 1"));
    }
    if (value.decimals() < 0 || value.decimals() > 6) {
      out.add(new InvalidField(at + ".decimals", "must be between 0 and 6"));
    }
  }

  private static void states(StreamEmitter emitter, List<InvalidField> out) {
    List<StreamSourceState> states = emitter.states();
    if (states.size() > MAX_STATES) {
      out.add(new InvalidField("emitter.states", "at most " + MAX_STATES + " states"));
    }
    List<String> names = states.stream().map(state -> state.name().strip()).toList();
    Set<String> values = new HashSet<>();
    emitter.state().forEach(value -> values.add(value.name()));
    int total = 0;
    for (int i = 0; i < states.size(); i++) {
      StreamSourceState state = states.get(i);
      String at = "emitter.states[" + i + "]";
      String name = names.get(i);
      if (!NAME.matcher(name).matches()) {
        out.add(new InvalidField(at + ".name", "must be letters, digits and underscores"));
      } else if (names.indexOf(name) < i) {
        out.add(new InvalidField(at + ".name", "is taken by another state"));
      }
      if (state.minMinutes() < 1 || state.maxMinutes() < state.minMinutes()) {
        out.add(new InvalidField(at + ".maxMinutes", "must be at least minMinutes, from 1"));
      }
      for (StreamStateNext next : state.next()) {
        if (!names.contains(next.to()) || next.weight() < 1) {
          out.add(new InvalidField(at + ".next", "must go to states of the source, weight from 1"));
          break;
        }
      }
      for (StreamStateHold hold : state.hold()) {
        if (!values.contains(hold.value()) || !Double.isFinite(hold.to())) {
          out.add(new InvalidField(at + ".hold", "must hold live values of the source"));
          break;
        }
      }
      if (state.startPercent() < 0) {
        out.add(new InvalidField(at + ".startPercent", "must not be negative"));
      }
      total += state.startPercent();
    }
    if (!states.isEmpty() && total != 100) {
      out.add(new InvalidField("emitter.states", "the start shares must add up to 100"));
    }
  }

  /**
   * The events: the states fields have values in, each notice, and the type field and regular name.
   * Checked against what the source keeps even while off, so turning it off loses nothing.
   */
  static void events(
      List<ResourceFieldDto> fields,
      StreamEmitter emitter,
      Map<String, List<String>> fieldStates,
      List<StreamNotice> notices,
      String typeField,
      String eventName,
      List<InvalidField> out) {
    Set<String> states = new HashSet<>();
    emitter.states().forEach(state -> states.add(state.name()));
    Set<String> values = new HashSet<>();
    emitter.state().forEach(value -> values.add(value.name()));
    Set<String> common = new HashSet<>();
    fields.forEach(field -> common.add(field.name().strip()));
    fieldStates.forEach((field, list) -> {
      if (!common.contains(field) || list == null || list.isEmpty() || !states.containsAll(list)) {
        out.add(
            new InvalidField(
                "fieldStates." + field, "must name a field and one or more states of the source"));
      }
    });
    if (notices.isEmpty()) {
      return;
    }
    String type = typeField.strip();
    String regular = eventName.strip();
    if (!NAME.matcher(type).matches() || common.contains(type)) {
      out.add(new InvalidField("typeField", "must be a field name the events do not use"));
    }
    if (!TYPE_NAME.matcher(regular).matches()) {
      out.add(new InvalidField("eventName", "must be 1 to 40 letters, digits or _ . : -"));
    }
    List<String> names = notices.stream().map(notice -> notice.name().strip()).toList();
    for (int i = 0; i < notices.size(); i++) {
      StreamNotice notice = notices.get(i);
      StreamNoticeTrigger trigger = notice.trigger();
      String at = "notices[" + i + "]";
      String name = names.get(i);
      if (!TYPE_NAME.matcher(name).matches()) {
        out.add(new InvalidField(at + ".name", "must be 1 to 40 letters, digits or _ . : -"));
      } else if (names.indexOf(name) < i || name.equals(regular)) {
        out.add(new InvalidField(at + ".name", "is taken by another event"));
      }
      if (trigger == null || trigger.kind() == null) {
        out.add(new InvalidField(at + ".trigger", "must say when it is sent"));
        continue;
      }
      switch (trigger.kind()) {
        case ENTER, EXIT -> {
          if (trigger.states().isEmpty() || !states.containsAll(trigger.states())) {
            out.add(new InvalidField(at + ".trigger.states", "must be states of the source"));
          }
        }
        case WHEN -> {
          if (trigger.condition() == null
              || trigger.condition().operator() == null
              || !values.contains(trigger.condition().value())
              || !Double.isFinite(trigger.condition().number())) {
            out.add(
                new InvalidField(
                    at + ".trigger.condition", "must compare a live value of the source"));
          }
        }
        case EVERY -> {
          if (trigger.everySeconds() < 1) {
            out.add(new InvalidField(at + ".trigger.everySeconds", "must be at least 1"));
          }
        }
      }
      List<InvalidField> own = ResourceFieldRules.problems(notice.fields());
      boolean clash =
          notice.fields().stream()
              .anyMatch(field ->
                  common.contains(field.name().strip()) || field.name().strip().equals(type));
      if (!own.isEmpty() || clash) {
        out.add(
            new InvalidField(
                at + ".fields", "must be valid fields not named as the common ones or the type"));
      }
    }
  }

  /** The rhythm: only the mode in use is checked, and the whole stream at its fastest. */
  static void rhythm(int eventsPerMinute, StreamRhythm rhythm, int count, List<InvalidField> out) {
    if (rhythm.mode() == null || rhythm.scope() == null) {
      out.add(new InvalidField("rhythm", "needs a mode and a scope"));
      return;
    }
    if (rhythm.scope() == StreamRateScope.PER_ENTITY
        && (long) fastest(eventsPerMinute, rhythm) * rhythm.factor(count) > MAX_PER_MINUTE) {
      out.add(
          new InvalidField(
              "rhythm.scope",
              "all sources together must stay within " + MAX_PER_MINUTE + " a minute"));
    }
    if (rhythm.mode() != StreamRhythmMode.RANDOM && !isRate(eventsPerMinute)) {
      out.add(new InvalidField("eventsPerMinute", "must be between 1 and " + MAX_PER_MINUTE));
    }
    switch (rhythm.mode()) {
      case RANDOM -> {
        if (!isRate(rhythm.minPerMinute())) {
          out.add(
              new InvalidField("rhythm.minPerMinute", "must be between 1 and " + MAX_PER_MINUTE));
        }
        if (!isRate(rhythm.maxPerMinute())) {
          out.add(
              new InvalidField("rhythm.maxPerMinute", "must be between 1 and " + MAX_PER_MINUTE));
        }
        if (rhythm.minPerMinute() > rhythm.maxPerMinute()) {
          out.add(new InvalidField("rhythm.maxPerMinute", "must not be below minPerMinute"));
        }
      }
      case BURSTS -> {
        int every = rhythm.burstEverySeconds();
        if (every < 2 || every > MAX_BURST_SECONDS) {
          out.add(
              new InvalidField(
                  "rhythm.burstEverySeconds", "must be between 2 and " + MAX_BURST_SECONDS));
        }
        if (rhythm.burstSeconds() < 1 || rhythm.burstSeconds() >= every) {
          out.add(new InvalidField("rhythm.burstSeconds", "must be from 1 and below the interval"));
        }
        if (!isRate(rhythm.burstPerMinute())) {
          out.add(
              new InvalidField("rhythm.burstPerMinute", "must be between 1 and " + MAX_PER_MINUTE));
        }
      }
      case DAILY -> {
        if (!(rhythm.peakFactor() >= 1 && rhythm.peakFactor() <= MAX_PEAK_FACTOR)) {
          out.add(new InvalidField("rhythm.peakFactor", "must be between 1 and 20"));
        }
        if (rhythm.peakHour() < 0 || rhythm.peakHour() > 23) {
          out.add(new InvalidField("rhythm.peakHour", "must be between 0 and 23"));
        }
      }
      case CONSTANT -> {
        // The base rate is all it has.
      }
    }
    StreamStop stop = rhythm.stop();
    if (stop != null) {
      long max = stop.kind() == StreamStopKind.EVENTS ? MAX_STOP_EVENTS : MAX_STOP_MINUTES;
      if (stop.kind() == null || stop.value() < 1 || stop.value() > max) {
        out.add(new InvalidField("rhythm.stop.value", "must be between 1 and " + max));
      }
    }
  }

  /** The fastest the stream sends in its mode, before counting sources. */
  static int fastest(int eventsPerMinute, StreamRhythm rhythm) {
    return switch (rhythm.mode()) {
      case RANDOM -> rhythm.maxPerMinute();
      case BURSTS -> Math.max(eventsPerMinute, rhythm.burstPerMinute());
      case DAILY -> (int) Math.ceil(eventsPerMinute * rhythm.peakFactor());
      case CONSTANT -> eventsPerMinute;
    };
  }

  /** The settings of the kinds turned on, each within its range. */
  static void chaos(StreamChaos chaos, List<InvalidField> out) {
    for (StreamChaosKind kind : chaos.active()) {
      switch (kind) {
        case DUPLICATES -> percent("duplicatePercent", chaos.duplicatePercent(), out);
        case OUT_OF_ORDER -> {
          percent("outOfOrderPercent", chaos.outOfOrderPercent(), out);
          within("maxDelaySeconds", chaos.maxDelaySeconds(), 300, out);
        }
        case MISSING_FIELDS -> percent("missingPercent", chaos.missingPercent(), out);
        case WRONG_TYPES -> percent("wrongTypePercent", chaos.wrongTypePercent(), out);
        case BROKEN_JSON -> percent("brokenJsonPercent", chaos.brokenJsonPercent(), out);
        case SPLIT_MESSAGES -> percent("splitPercent", chaos.splitPercent(), out);
        case SCHEMA_DRIFT -> within("driftEveryMinutes", chaos.driftEveryMinutes(), 1440, out);
        case DISCONNECTS -> {
          within("disconnectEveryMinutes", chaos.disconnectEveryMinutes(), 1440, out);
          within("disconnectSeconds", chaos.disconnectSeconds(), 600, out);
        }
        case MASS_DISCONNECT -> within("massEveryMinutes", chaos.massEveryMinutes(), 1440, out);
        case SLOW_CONSUMER -> {
          within("stallEveryMinutes", chaos.stallEveryMinutes(), 1440, out);
          within("stallSeconds", chaos.stallSeconds(), 300, out);
        }
        case TOKEN_EXPIRY -> within("tokenMinutes", chaos.tokenMinutes(), 1440, out);
        case REJECT_CONNECTIONS -> {
          percent("rejectPercent", chaos.rejectPercent(), out);
          if (!REJECT_STATUSES.contains(chaos.rejectStatus())) {
            out.add(new InvalidField("chaos.rejectStatus", "must be 401, 429 or 503"));
          }
        }
        case SLOW_HANDSHAKE -> within("handshakeSeconds", chaos.handshakeSeconds(), 60, out);
      }
    }
  }

  private static void percent(String name, int value, List<InvalidField> out) {
    within(name, value, 100, out);
  }

  private static void within(String name, int value, int max, List<InvalidField> out) {
    if (value < 1 || value > max) {
      out.add(new InvalidField("chaos." + name, "must be between 1 and " + max));
    }
  }

  private static boolean isRate(int value) {
    return value >= 1 && value <= MAX_PER_MINUTE;
  }

  private static List<InvalidField> prefixed(String prefix, List<InvalidField> problems) {
    List<InvalidField> out = new ArrayList<>(problems.size());
    for (InvalidField problem : problems) {
      String field = problem.field();
      out.add(
          new InvalidField(
              field.startsWith("fields") ? prefix + field.substring("fields".length()) : field,
              problem.message()));
    }
    return out;
  }
}
