package com.embedlab.instruments;

import com.embedlab.instruments.decode.Decoders;
import com.embedlab.instruments.graph.GraphData;
import com.embedlab.instruments.graph.GraphExport;
import com.embedlab.instruments.signal.Measurements;
import com.embedlab.instruments.signal.Trace;
import com.embedlab.instruments.timing.TimingDiagram;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class InstrumentsTest {

    /** Square wave 0 / vHigh with the given period and duty (ns). */
    private static Trace pwm(long periodNs, double duty, double vHigh, int periods) {
        Trace t = new Trace("pwm", "V");
        for (int p = 0; p < periods; p++) {
            t.add(p * periodNs, vHigh);
            t.add(p * periodNs + (long) (periodNs * duty), 0);
        }
        t.add(periods * periodNs, vHigh);
        return t;
    }

    @Test void measurementsOnPwm() {
        Trace t = pwm(1_000_000, 0.25, 3.3, 20);                 // 1 kHz, 25 %
        Measurements.Result m = Measurements.measure(t, 0, 20_000_000);
        assertEquals(1000.0, m.frequency(), 1e-6);
        assertEquals(1e-3, m.period(), 1e-12);
        assertEquals(0.25, m.duty(), 1e-9);
        assertEquals(3.3, m.vpp(), 1e-9);
        assertEquals(0.825, m.vavg(), 1e-6);                     // duty × V
        assertEquals(1.65, m.vrms(), 1e-6);                      // V × √duty
    }

    /** Trace from a timing-diagram signal, scaling one diagram time unit to {@code unitNs}. */
    private static Trace fromDiagram(TimingDiagram d, String signal, long unitNs, double v) {
        Trace t = new Trace(signal, "V");
        TimingDiagram.Signal s = d.signals.stream().filter(x -> x.name().equals(signal)).findFirst().orElseThrow();
        for (TimingDiagram.Segment g : s.segments()) t.add((long) (g.t0() * unitNs), g.level() == 1 ? v : 0);
        t.add((long) (d.end() * unitNs), v);
        return t;
    }

    @Test void uartDecoder() {
        int baud = 9600;
        long bit = Math.round(1e9 / baud);
        Trace t = new Trace("tx", "V");
        t.add(0, 3.3);
        long now = bit;
        for (char c : "Hi".toCharArray()) {
            int[] lv = new int[10];
            lv[0] = 0;
            for (int i = 0; i < 8; i++) lv[1 + i] = (c >> i) & 1;
            lv[9] = 1;
            for (int l : lv) { t.add(now, l * 3.3); now += bit; }
        }
        t.add(now + bit, 3.3);
        List<Decoders.Annotation> a = Decoders.uart(t, baud, 1.65, 0, now + 2 * bit);
        assertEquals(2, a.size());
        assertEquals("0x48 'H'", a.get(0).label());
        assertEquals("0x69 'i'", a.get(1).label());
        // the diagram generator agrees with the decoder
        Trace d = fromDiagram(TimingDiagram.uartFrame('A', baud), "TX", bit, 3.3);
        assertEquals("0x41 'A'", Decoders.uart(d, baud, 1.65, 0, 12 * bit).get(0).label());
    }

    @Test void spiAllModes() {
        for (int mode = 0; mode < 4; mode++) {
            TimingDiagram d = TimingDiagram.spiByte(0xA5, mode);
            long u = 1_000;   // one half-clock = 1 µs
            Trace sck = fromDiagram(d, "SCLK", u, 3.3), mosi = fromDiagram(d, "MOSI", u, 3.3), cs = fromDiagram(d, "CS", u, 3.3);
            List<Decoders.Annotation> a = Decoders.spi(sck, mosi, null, cs, mode, 1.65, 0, (long) (d.end() * u));
            assertEquals(1, a.size(), "mode " + mode);
            assertEquals("MOSI 0xA5", a.get(0).label(), "mode " + mode);
            // the sampling edge at each marker has the documented direction
            boolean rising = Decoders.spiSampleEdge(mode).startsWith("rising");
            for (TimingDiagram.Marker m : d.markers) {
                long t = (long) (m.t() * u);
                boolean before = sck.valueAt(t - 1) > 1.65, after = sck.valueAt(t) > 1.65;
                assertEquals(rising, !before && after, "mode " + mode + " edge at " + m.t());
            }
        }
        assertEquals("rising (CPOL 0, CPHA 0)", Decoders.spiSampleEdge(0));
        assertEquals("falling (CPOL 1, CPHA 0)", Decoders.spiSampleEdge(2));
    }

    @Test void i2cDecoder() {
        TimingDiagram d = TimingDiagram.i2cWrite(0x3C, 0x41);
        long u = 2_500;   // 2.5 µs per slot (100 kHz clock)
        Trace scl = fromDiagram(d, "SCL", u, 3.3), sda = fromDiagram(d, "SDA", u, 3.3);
        List<String> labels = Decoders.i2c(scl, sda, 1.65, 0, (long) (d.end() * u)).stream().map(Decoders.Annotation::label).toList();
        assertEquals(List.of("S", "Addr 0x3C W ACK", "0x41 'A' ACK", "P"), labels);
    }

    @Test void canDecoder() {
        long bit = 2_000;                                          // 500 kbit/s
        Trace t = new Trace("can", "V");
        t.add(0, 3.3);
        long now = 30 * bit;                                       // idle first
        for (com.embedlab.core.can.CanFrame f : List.of(new com.embedlab.core.can.CanFrame(0x123, new byte[]{1, 2, 3}),
                new com.embedlab.core.can.CanFrame(0x7FF, new byte[0]))) {
            boolean[] bits = f.transmitBits(null);
            int[] len = new int[1];
            f.transmitBits(len);
            bits[len[0] + 1] = false;                              // a receiver acknowledges
            for (boolean b : bits) { t.add(now, b ? 3.3 : 0); now += bit; }
            now += 15 * bit;
        }
        t.add(now, 3.3);
        List<Decoders.Annotation> a = Decoders.can(t, 500_000, 1.65, 0, now);
        assertEquals(2, a.size(), a.toString());
        assertEquals("ID 0x123 [3] 01 02 03 ACK", a.get(0).label());
        assertEquals("ID 0x7FF [0] ACK", a.get(1).label());
        assertFalse(a.get(0).error());
    }

    @Test void pulseWidthsForUltrasonic() {
        Trace t = new Trace("echo", "V");
        t.add(0, 0);
        t.add(1_000_000, 5);
        t.add(1_000_000 + 2_041_000, 0);
        List<Decoders.Annotation> a = Decoders.pulses(t, 2.5, 0, 5_000_000, true);
        assertEquals("2041.0 µs → 35.0 cm", a.get(0).label());
    }

    @Test void serialBaudMismatchGarbles() {
        byte[] hello = "Hello\n".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        // matching (and within tolerance: 115200 vs the VMCU's 111111) reads correctly
        assertArrayEquals(hello, com.embedlab.instruments.decode.SerialLine.receive(hello, 9600, 9600).bytes());
        assertArrayEquals(hello, com.embedlab.instruments.decode.SerialLine.receive(hello, 111_111, 115_200).bytes());
        // a wrong rate gives different bytes, deterministically
        var wrong = com.embedlab.instruments.decode.SerialLine.receive(hello, 9600, 115_200);
        assertFalse(java.util.Arrays.equals(hello, wrong.bytes()));
        assertArrayEquals(wrong.bytes(), com.embedlab.instruments.decode.SerialLine.receive(hello, 9600, 115_200).bytes());
        var slow = com.embedlab.instruments.decode.SerialLine.receive(hello, 115_200, 9600);
        assertTrue(slow.bytes().length < hello.length, "a much slower receiver sees fewer bytes");
        assertTrue(com.embedlab.instruments.decode.SerialLine.display(new byte[]{'A', (byte) 0xF0}).endsWith("�"));
    }

    @Test void graphExport() {
        GraphData g = new GraphData("LDR response", "Illuminance", "lux", "ADC code", "");
        GraphData.Series s = g.addSeries("U1");
        s.add(10, 2048);
        s.add(100, 3120);
        String csv = GraphExport.csv(g);
        assertTrue(csv.contains("Illuminance (lux),U1"), csv);
        assertTrue(csv.contains("10,2048"));
        String svg = GraphExport.svg(g, 640, 400);
        assertTrue(svg.startsWith("<?xml") && svg.contains("LDR response") && svg.contains("Illuminance (lux)"));
        GraphData bars = new GraphData("Cycles", "Run", "", "Cycles", "");
        bars.kind = GraphData.Kind.BAR;
        bars.categories.addAll(List.of("8051", "RV32I"));
        GraphData.Series b = bars.addSeries("cycles");
        b.add(0, 1200);
        b.add(1, 800);
        assertTrue(GraphExport.csv(bars).contains("8051,1200"));
        assertTrue(TimingDiagram.uartFrame('A', 9600).svg(800).contains("START"));
    }
}
