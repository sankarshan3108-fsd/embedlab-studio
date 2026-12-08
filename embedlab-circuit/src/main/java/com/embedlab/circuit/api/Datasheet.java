package com.embedlab.circuit.api;

import java.util.List;

/** The datasheet card shown for every component: pin-out, key specs and typical application. */
public record Datasheet(String partNumber, String description, List<String> pinout, List<String> specs, String application) {

    public static Datasheet of(String part, String description, List<String> pinout, List<String> specs, String application) {
        return new Datasheet(part, description, pinout, specs, application);
    }
}
