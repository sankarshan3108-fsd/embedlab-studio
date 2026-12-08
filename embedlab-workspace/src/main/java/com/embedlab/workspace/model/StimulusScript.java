package com.embedlab.workspace.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.ArrayList;
import java.util.List;

/**
 * "Code for the components": a timeline of input actions that is replayed exactly on every run.
 * Steps can be edited in a table; {@link #script} holds the same steps in text form (one per line), e.g.
 * <pre>
 * t=2s press BTN1 for 200ms
 * t=0..10s sweep U2.temperature 20 -> 80
 * t=5s set U3.distance = 35
 * t=3s uart UART1 send "ON\n"
 * </pre>
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class StimulusScript {
    public List<StimulusStep> steps = new ArrayList<>();
    /** Optional free-text script; when non-blank it is parsed and takes precedence over {@link #steps}. */
    public String script = "";
    public boolean useScript = false;

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class StimulusStep {
        /** Start time in seconds. */
        public double time;
        /** PRESS, RELEASE, PULSE, SET, SWEEP, UART_SEND. */
        public String action = "SET";
        /** Component id (e.g. "BTN1") or serial port name. */
        public String target = "";
        /** Property name for SET/SWEEP (e.g. "temperature", "distance", "lux", "position"). */
        public String property = "";
        /** Value for SET, start value for SWEEP, text for UART_SEND. */
        public String value = "";
        /** End value for SWEEP. */
        public String endValue = "";
        /** Duration in seconds for PULSE and SWEEP. */
        public double duration;

        public StimulusStep() {}

        public StimulusStep(double time, String action, String target, String property, String value, String endValue, double duration) {
            this.time = time; this.action = action; this.target = target; this.property = property;
            this.value = value; this.endValue = endValue; this.duration = duration;
        }
    }
}
