package com.embedlab.workspace.sim;

import com.embedlab.circuit.sim.CircuitEngine;
import com.embedlab.core.SimTime;
import com.embedlab.workspace.model.StimulusScript;
import com.embedlab.workspace.model.StimulusScript.StimulusStep;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Replays a {@link StimulusScript} exactly: every action happens at a fixed simulated time on every run, so results
 * are repeatable. Script syntax (one action per line, # starts a comment):
 * <pre>
 * t=2s press BTN1 for 200ms
 * t=2.5s release BTN1
 * t=1s toggle SW1
 * t=5s set U3.distance = 35
 * t=0..10s sweep U2.temperature 20 -> 80
 * t=3s send U1 "ON\n"            (also: UART U1 send "ON\n" at 3s)
 * </pre>
 */
public final class StimulusPlayer {

    public record Event(long timeNs, String description, Consumer<CircuitEngine> action) {}

    public record ParseError(int line, String message) {}

    private final List<Event> events = new ArrayList<>();
    private int index;

    public StimulusPlayer(List<StimulusStep> steps, SerialHub serial) {
        for (StimulusStep s : steps) expand(s, serial);
        events.sort(Comparator.comparingLong(Event::timeNs));
    }

    public static StimulusPlayer of(StimulusScript script, SerialHub serial) {
        List<StimulusStep> steps = script.useScript && script.script != null && !script.script.isBlank()
                ? parse(script.script, new ArrayList<>()) : script.steps;
        return new StimulusPlayer(steps, serial);
    }

    public List<Event> events() { return events; }

    /** Time of the next action not yet applied, or {@link Long#MAX_VALUE}. */
    public long nextTime() { return index < events.size() ? events.get(index).timeNs() : Long.MAX_VALUE; }

    /** Apply every action due at or before {@code now}. Returns the descriptions applied. */
    public List<String> applyDue(CircuitEngine e, long now) {
        List<String> done = new ArrayList<>();
        while (index < events.size() && events.get(index).timeNs() <= now) {
            Event ev = events.get(index++);
            ev.action().accept(e);
            done.add(ev.description());
        }
        return done;
    }

    private void expand(StimulusStep s, SerialHub serial) {
        long t = SimTime.ofSeconds(s.time);
        String target = s.target == null ? "" : s.target.trim();
        String action = s.action == null ? "SET" : s.action.toUpperCase(Locale.ROOT);
        switch (action) {
            case "PRESS", "PULSE" -> {
                events.add(new Event(t, "press " + target, e -> e.press(target, true)));
                if (s.duration > 0) {
                    events.add(new Event(t + SimTime.ofSeconds(s.duration), "release " + target, e -> e.press(target, false)));
                }
            }
            case "RELEASE" -> events.add(new Event(t, "release " + target, e -> e.press(target, false)));
            case "TOGGLE" -> events.add(new Event(t, "toggle " + target, e -> { e.press(target, true); e.press(target, false); }));
            case "SET" -> {
                String prop = s.property, val = s.value;
                events.add(new Event(t, "set " + target + "." + prop + " = " + val, e -> e.setProperty(target, prop, val)));
            }
            case "SWEEP" -> {
                double from = Double.parseDouble(s.value), to = Double.parseDouble(s.endValue);
                long dur = Math.max(1, SimTime.ofSeconds(s.duration));
                int n = (int) Math.max(2, Math.min(1000, dur / (10 * SimTime.MS) + 1));
                for (int i = 0; i < n; i++) {
                    double frac = i / (double) (n - 1);
                    String v = fmt(from + (to - from) * frac);
                    String prop = s.property;
                    events.add(new Event(t + (long) (dur * frac), "sweep " + target + "." + prop + " = " + v,
                            e -> e.setProperty(target, prop, v)));
                }
            }
            case "UART_SEND", "SEND" -> {
                String text = s.value == null ? "" : s.value;
                events.add(new Event(t, "send " + target + " \"" + text.replace("\n", "\\n") + "\"", e -> {
                    if (serial != null) serial.send(target, 0, text);
                }));
            }
            default -> throw new IllegalArgumentException("Unknown stimulus action '" + s.action + "'.");
        }
    }

    private static String fmt(double v) {
        return v == Math.rint(v) ? String.valueOf((long) v) : String.format(Locale.ROOT, "%.4f", v);
    }

    // ------------------------------------------------------------------ script parsing

    private static final String NUM = "([0-9]+(?:\\.[0-9]+)?)";
    private static final Pattern TIME = Pattern.compile("t\\s*=\\s*" + NUM + "\\s*(s|ms|us|µs)?(?:\\s*\\.\\.\\s*" + NUM + "\\s*(s|ms|us|µs)?)?",
            Pattern.CASE_INSENSITIVE);

    private static double seconds(String num, String unit) {
        double v = Double.parseDouble(num);
        if (unit == null) return v;
        return switch (unit.toLowerCase(Locale.ROOT)) {
            case "ms" -> v / 1e3;
            case "us", "µs" -> v / 1e6;
            default -> v;
        };
    }

    private static String unescape(String s) { return s.replace("\\n", "\n").replace("\\r", "\r").replace("\\t", "\t"); }

    /** Parse the text script into steps; problems are added to {@code errors} (line numbers start at 1). */
    public static List<StimulusStep> parse(String script, List<ParseError> errors) {
        List<StimulusStep> out = new ArrayList<>();
        String[] lines = script.split("\n");
        for (int i = 0; i < lines.length; i++) {
            String raw = lines[i];
            String line = raw.replaceAll("(#|//).*$", "").trim();
            if (line.isEmpty()) continue;
            try {
                out.add(parseLine(line));
            } catch (RuntimeException e) {
                errors.add(new ParseError(i + 1, e.getMessage()));
            }
        }
        return out;
    }

    private static StimulusStep parseLine(String line) {
        // "UART U1 send "text" at 3s" form
        Matcher at = Pattern.compile("(?i)^(?:uart\\s+)?(\\S+)\\s+send\\s+\"(.*)\"\\s+at\\s+([0-9.]+)\\s*(s|ms|us)?$").matcher(line);
        if (at.find()) return new StimulusStep(seconds(at.group(3), at.group(4)), "UART_SEND", at.group(1), "", unescape(at.group(2)), "", 0);

        Matcher tm = TIME.matcher(line);
        if (!tm.lookingAt()) throw new IllegalArgumentException("Start the line with a time, e.g. t=2s or t=0..10s.");
        double t0 = seconds(tm.group(1), tm.group(2));
        Double t1 = tm.group(3) == null ? null : seconds(tm.group(3), tm.group(4) != null ? tm.group(4) : tm.group(2));
        String rest = line.substring(tm.end()).trim();
        String[] w = rest.split("\\s+");
        if (w.length < 2) throw new IllegalArgumentException("Expected an action and a target, e.g. 'press BTN1'.");
        String verb = w[0].toLowerCase(Locale.ROOT);
        switch (verb) {
            case "press", "pulse" -> {
                double dur = 0;
                Matcher m = Pattern.compile("(?i)for\\s+([0-9.]+)\\s*(s|ms|us)?").matcher(rest);
                if (m.find()) dur = seconds(m.group(1), m.group(2));
                return new StimulusStep(t0, "PRESS", w[1], "", "", "", dur);
            }
            case "release" -> { return new StimulusStep(t0, "RELEASE", w[1], "", "", "", 0); }
            case "toggle", "click" -> { return new StimulusStep(t0, "TOGGLE", w[1], "", "", "", 0); }
            case "set" -> {
                Matcher m = Pattern.compile("(?i)^set\\s+([A-Za-z0-9_]+)[.\\s]([A-Za-z0-9_]+)\\s*=?\\s*(\\S+)$").matcher(rest);
                if (!m.find()) throw new IllegalArgumentException("Write: set PART.property = value  (e.g. set U3.distance = 35).");
                return new StimulusStep(t0, "SET", m.group(1), m.group(2), m.group(3), "", 0);
            }
            case "sweep" -> {
                if (t1 == null) throw new IllegalArgumentException("A sweep needs a time range, e.g. t=0..10s sweep U2.temperature 20 -> 80.");
                Matcher m = Pattern.compile("(?i)^sweep\\s+([A-Za-z0-9_]+)[.\\s]([A-Za-z0-9_]+)\\s+(-?[0-9.]+)\\s*(?:->|→|to)\\s*(-?[0-9.]+)").matcher(rest);
                if (!m.find()) throw new IllegalArgumentException("Write: sweep PART.property FROM -> TO.");
                return new StimulusStep(t0, "SWEEP", m.group(1), m.group(2), m.group(3), m.group(4), t1 - t0);
            }
            case "send", "uart" -> {
                Matcher m = Pattern.compile("(?i)^(?:uart\\s+)?(?:send\\s+)?([A-Za-z0-9_]+)\\s+(?:send\\s+)?\"(.*)\"$").matcher(rest);
                if (!m.find()) throw new IllegalArgumentException("Write: send U1 \"text\\n\".");
                return new StimulusStep(t0, "UART_SEND", m.group(1), "", unescape(m.group(2)), "", 0);
            }
            default -> throw new IllegalArgumentException("Unknown action '" + w[0] + "'. Use press, release, toggle, set, sweep or send.");
        }
    }
}
