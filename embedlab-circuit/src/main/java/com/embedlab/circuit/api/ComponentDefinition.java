package com.embedlab.circuit.api;

import com.embedlab.circuit.model.Schematic.PlacedComponent;

import java.util.List;

/**
 * Everything EmbedLab needs to know about a component type: symbol, pins, properties, datasheet card and
 * simulation behaviour. New components are added by implementing this interface and registering it through a
 * {@link ComponentProvider} (Java ServiceLoader) — no UI changes are needed.
 */
public interface ComponentDefinition {

    /** Stable type id stored in practical files, e.g. "RESISTOR". Never change it once released. */
    String type();

    String displayName();

    /** Palette group: Power, Passives, Inputs, Outputs, Instruments, Boards &amp; ICs, Communication. */
    String category();

    /** Reference-designator prefix ("R", "D", "SW", "U"...). */
    String prefix();

    /** Pins in the local (unrotated) frame. */
    List<PinDef> pins();

    /** Pins for a specific instance (override when pins depend on properties). */
    default List<PinDef> pins(PlacedComponent pc) { return pins(); }

    /** Local bounding box used for hit-testing and selection. */
    Bounds bounds();

    default Bounds bounds(PlacedComponent pc) { return bounds(); }

    List<PropertyDef> properties();

    Datasheet datasheet();

    /** Draw the symbol in the local frame. {@code dc.model()} is non-null while simulating (live visuals). */
    void draw(SymbolPainter p, DrawContext dc);

    /** Create the simulation behaviour for one placed instance. */
    ComponentModel createModel(PlacedComponent pc);

    /** Create the model with access to the practical (programs, services). Boards override this one. */
    default ComponentModel createModel(PlacedComponent pc, ModelContext ctx) { return createModel(pc); }

    /** One-line description for the palette and hover tooltip. */
    default String summary() { return displayName(); }

    /** Content tag for "Learn more" links. */
    default String learnMoreTag() { return "component:" + type(); }

    /** True if clicking the component while running does something (buttons, switches). */
    default boolean interactive() { return false; }

    /** Whether ERC should warn if this pin is left unconnected. */
    default boolean requiresConnection(PinDef pin) {
        return switch (pin.kind()) {
            case PASSIVE, INPUT, ANALOG, POWER_IN -> true;
            default -> false;
        };
    }

    /** Nominal voltage a POWER_OUT pin provides (for ERC), NaN if unknown. */
    default double nominalVoltage(PlacedComponent pc, String pin) { return Double.NaN; }

    /** Maximum safe voltage on a pin (e.g. 3.6 V for a 3.3 V-only input); +∞ if unrestricted. */
    default double pinMaxVoltage(PlacedComponent pc, String pin) { return Double.POSITIVE_INFINITY; }

    /**
     * Global net name a pin joins everywhere in the schematic (e.g. "GND" for ground symbols, "+5V" for a rail
     * symbol), or null. Pins with the same global name are connected without wires.
     */
    default String globalNet(PlacedComponent pc, String pin) { return null; }

    /** Capability tags used by the UI, e.g. {@link #CAP_SERIAL} or {@link #CAP_PROGRAMMABLE}. */
    default java.util.Set<String> capabilities() { return java.util.Set.of(); }

    /** The part produces/consumes UART text that the Serial Monitor can show. */
    String CAP_SERIAL = "serial";
    /** The part runs a program (has a Program property, registers and memory). */
    String CAP_PROGRAMMABLE = "programmable";

    record Bounds(int x, int y, int w, int h) {}
}
