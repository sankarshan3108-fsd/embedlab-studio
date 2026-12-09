package com.embedlab.instruments.timing;

import java.util.ArrayList;
import java.util.List;

/**
 * A labelled timing diagram: digital signals as level segments, bus signals as labelled value boxes, and
 * vertical markers. Generated for peripheral lessons and drawn by the UI (canvas) or exported as SVG.
 */
public final class TimingDiagram {

    /** A segment of a signal: digital level (0/1, or -1 = high-Z) or a bus value label. */
    public record Segment(double t0, double t1, int level, String label) {}

    public record Signal(String name, boolean bus, List<Segment> segments) {}

    public record Marker(double t, String label) {}

    public final String title;
    public final String timeUnit;
    public final List<Signal> signals = new ArrayList<>();
    public final List<Marker> markers = new ArrayList<>();
    public String caption = "";

    public TimingDiagram(String title, String timeUnit) { this.title = title; this.timeUnit = timeUnit; }

    public double end() {
        double e = 0;
        for (Signal s : signals) for (Segment g : s.segments) e = Math.max(e, g.t1);
        return e;
    }

    private static Signal digital(String name, int[] levels, double step, double offset) {
        List<Segment> seg = new ArrayList<>();
        for (int i = 0; i < levels.length; i++) seg.add(new Segment(offset + i * step, offset + (i + 1) * step, levels[i], null));
        return new Signal(name, false, seg);
    }

    // ------------------------------------------------------------------ generators

    /** UART 8N1 frame for one byte: idle, start bit, data bits LSB first, stop bit. Time unit: bit periods. */
    public static TimingDiagram uartFrame(int value, int baud) {
        TimingDiagram d = new TimingDiagram(String.format("UART 8N1 frame: 0x%02X at %d baud (bit time %.2f µs)", value & 0xFF, baud, 1e6 / baud), "bit");
        int[] lv = new int[12];
        lv[0] = 1;
        lv[1] = 0;
        for (int i = 0; i < 8; i++) lv[2 + i] = (value >> i) & 1;
        lv[10] = 1;
        lv[11] = 1;
        d.signals.add(digital("TX", lv, 1, 0));
        List<Segment> bus = new ArrayList<>();
        bus.add(new Segment(1, 2, 0, "START"));
        for (int i = 0; i < 8; i++) bus.add(new Segment(2 + i, 3 + i, 0, "D" + i + "=" + ((value >> i) & 1)));
        bus.add(new Segment(10, 11, 0, "STOP"));
        d.signals.add(new Signal("Bits", true, bus));
        d.markers.add(new Marker(1, "falling edge starts the frame"));
        d.caption = "Idle is HIGH. 1 start + 8 data (LSB first) + 1 stop = 10 bits; one frame takes 10 / baud seconds.";
        return d;
    }

    /** One SPI byte (MSB first) in the given mode, with CS, SCLK, MOSI and sample markers. Time unit: half clock periods. */
    public static TimingDiagram spiByte(int value, int mode) {
        int cpol = mode >> 1 & 1, cpha = mode & 1;
        TimingDiagram d = new TimingDiagram(String.format("SPI mode %d (CPOL=%d, CPHA=%d): byte 0x%02X", mode, cpol, cpha, value & 0xFF), "½ clock");
        int halves = 16;
        int[] cs = new int[halves + 2], sck = new int[halves + 2], mosi = new int[halves + 2];
        cs[0] = 1;
        cs[halves + 1] = 1;
        sck[0] = cpol;
        sck[halves + 1] = cpol;
        mosi[0] = -1;
        mosi[halves + 1] = -1;
        for (int i = 0; i < halves; i++) {
            boolean firstHalf = i % 2 == 0;
            // CPHA 0: first half of each bit at the idle level, sample on the mid-bit (leading) edge.
            // CPHA 1: clock leaves idle at the start of the bit (data changes), sample on the mid-bit (trailing) edge.
            sck[1 + i] = cpha == 0 ? (firstHalf ? cpol : 1 - cpol) : (firstHalf ? 1 - cpol : cpol);
            mosi[1 + i] = (value >> (7 - i / 2)) & 1;
        }
        d.signals.add(digital("CS", cs, 1, 0));
        d.signals.add(digital("SCLK", sck, 1, 0));
        d.signals.add(digital("MOSI", mosi, 1, 0));
        for (int b = 0; b < 8; b++) d.markers.add(new Marker(2 + 2 * b, b == 0 ? "sample" : ""));
        d.caption = "Data are sampled on the " + (mode == 0 || mode == 3 ? "rising" : "falling") + " SCLK edge and shifted on the other edge.";
        return d;
    }

    /** I2C write of one data byte to a 7-bit address (with ACKs). Time unit: bit slots. */
    public static TimingDiagram i2cWrite(int address, int data) {
        TimingDiagram d = new TimingDiagram(String.format("I2C write: address 0x%02X, data 0x%02X", address & 0x7F, data & 0xFF), "slot");
        List<Integer> sda = new ArrayList<>(), scl = new ArrayList<>();
        List<Segment> bus = new ArrayList<>();
        sda.add(1); scl.add(1);                       // idle
        sda.add(0); scl.add(1);                       // START: SDA falls while SCL high
        int frame = ((address & 0x7F) << 1);         // R/W = 0 (write)
        int slot = 2;
        for (int[] part : new int[][]{{frame, 1}, {data & 0xFF, 0}}) {
            for (int i = 7; i >= 0; i--) {
                int b = (part[0] >> i) & 1;
                sda.add(b); scl.add(0);
                sda.add(b); scl.add(1);
            }
            bus.add(new Segment(slot, slot + 16, 0, part[1] == 1 ? String.format("addr 0x%02X + W", address & 0x7F) : String.format("data 0x%02X", data & 0xFF)));
            sda.add(0); scl.add(0);                   // ACK from the receiver
            sda.add(0); scl.add(1);
            bus.add(new Segment(slot + 16, slot + 18, 0, "ACK"));
            slot += 18;
        }
        sda.add(0); scl.add(1);
        sda.add(1); scl.add(1);                       // STOP: SDA rises while SCL high
        d.signals.add(digital("SCL", scl.stream().mapToInt(Integer::intValue).toArray(), 1, 0));
        d.signals.add(digital("SDA", sda.stream().mapToInt(Integer::intValue).toArray(), 1, 0));
        d.signals.add(new Signal("Bus", true, bus));
        d.markers.add(new Marker(1, "START"));
        d.markers.add(new Marker(slot + 1, "STOP"));
        d.caption = "SDA may change only while SCL is LOW; a change while SCL is HIGH is START (falling) or STOP (rising).";
        return d;
    }

    /** PWM waveform for a duty cycle over a few periods. Time unit: periods. */
    public static TimingDiagram pwm(double duty, int periods) {
        TimingDiagram d = new TimingDiagram(String.format("PWM, duty %.0f %%", duty * 100), "period");
        List<Segment> seg = new ArrayList<>();
        for (int p = 0; p < periods; p++) {
            if (duty > 0) seg.add(new Segment(p, p + duty, 1, null));
            if (duty < 1) seg.add(new Segment(p + duty, p + 1, 0, null));
        }
        d.signals.add(new Signal("OUT", false, seg));
        d.caption = "Average voltage = duty × V_high.";
        return d;
    }

    /** SVG rendering. */
    public String svg(int width) {
        int left = 70, rowH = 46, top = 44;
        double end = Math.max(1e-9, end());
        int h = top + signals.size() * rowH + 50;
        double sx = (width - left - 20) / end;
        StringBuilder sb = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"" + width
                + "\" height=\"" + h + "\" font-family=\"Source Sans 3, Arial, sans-serif\">\n<rect width=\"100%\" height=\"100%\" fill=\"#fff\"/>\n");
        sb.append("<text x=\"10\" y=\"22\" font-size=\"14\" font-weight=\"bold\">").append(title.replace("&", "&amp;").replace("<", "&lt;")).append("</text>\n");
        for (int r = 0; r < signals.size(); r++) {
            Signal s = signals.get(r);
            int y = top + r * rowH;
            sb.append(String.format("<text x=\"8\" y=\"%d\" font-size=\"12\">%s</text>\n", y + 20, s.name()));
            for (Segment g : s.segments()) {
                double x0 = left + g.t0() * sx, x1 = left + g.t1() * sx;
                if (s.bus()) {
                    sb.append(String.format(java.util.Locale.ROOT, "<rect x=\"%.1f\" y=\"%d\" width=\"%.1f\" height=\"22\" fill=\"#DDF4FF\" stroke=\"#0969DA\"/>"
                            + "<text x=\"%.1f\" y=\"%d\" font-size=\"9\" text-anchor=\"middle\">%s</text>\n", x0, y + 6, x1 - x0, (x0 + x1) / 2, y + 21,
                            g.label() == null ? "" : g.label()));
                } else {
                    double yy = g.level() < 0 ? y + 17 : g.level() == 1 ? y + 6 : y + 28;
                    String col = g.level() < 0 ? "#9CA3AF" : "#0969DA";
                    sb.append(String.format(java.util.Locale.ROOT, "<line x1=\"%.1f\" y1=\"%.1f\" x2=\"%.1f\" y2=\"%.1f\" stroke=\"%s\" stroke-width=\"2\"/>\n",
                            x0, yy, x1, yy, col));
                    sb.append(String.format(java.util.Locale.ROOT, "<line x1=\"%.1f\" y1=\"%d\" x2=\"%.1f\" y2=\"%d\" stroke=\"%s\" stroke-width=\"1\"/>\n",
                            x0, y + 6, x0, y + 28, "#0969DA33"));
                }
            }
        }
        for (Marker m : markers) {
            double x = left + m.t() * sx;
            sb.append(String.format(java.util.Locale.ROOT, "<line x1=\"%.1f\" y1=\"%d\" x2=\"%.1f\" y2=\"%d\" stroke=\"#CF222E\" stroke-dasharray=\"3,3\"/>",
                    x, top, x, top + signals.size() * rowH));
            if (!m.label().isBlank())
                sb.append(String.format(java.util.Locale.ROOT, "<text x=\"%.1f\" y=\"%d\" font-size=\"9\" fill=\"#CF222E\">%s</text>\n", x + 3, top - 4, m.label()));
        }
        sb.append(String.format("<text x=\"10\" y=\"%d\" font-size=\"10\" fill=\"#57606A\">%s</text>\n", h - 12, caption));
        return sb.append("</svg>\n").toString();
    }
}
