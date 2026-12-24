package com.embedlab.workspace.sim;

import com.embedlab.core.tinyml.MiniQuantizer;
import com.embedlab.isa.arm.ArmCore;
import com.embedlab.mcu.net.VirtualNetwork;
import com.embedlab.workspace.boards.ArduinoBoard;
import com.embedlab.workspace.boards.ArduinoBoardModel;
import com.embedlab.workspace.boards.FpgaBoard;
import com.embedlab.workspace.boards.FpgaBoardModel;
import com.embedlab.workspace.boards.Lpc2148Board;
import com.embedlab.workspace.boards.Lpc2148BoardModel;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Accuracy suite of the 25CS211 lab manual (spec §14): every Static and Dynamic program exactly as the Lab Manual guide
 * ships it (read from embedlab-content, not a copy) runs headless in a student-style circuit and is checked against the
 * expected behaviour. One test per experiment; each runs both of its programs.
 */
@Timeout(value = 300, unit = TimeUnit.SECONDS)
class ManualAccuracyTest {

    static final Path CODE = Path.of("..", "embedlab-content", "src", "main", "resources", "content", "labmanual", "code");

    static String shipped(String name) {
        try {
            return Files.readString(CODE.resolve(name));
        } catch (IOException e) {
            throw new AssertionError("shipped program missing: " + CODE.resolve(name).toAbsolutePath(), e);
        }
    }

    private Bench b;

    @AfterEach void stop() { if (b != null) b.stop(); }

    private void restart(Bench next) {
        if (b != null) b.stop();
        b = next;
    }

    private void noErrors() { assertTrue(b.reports.stream().noneMatch(SimEnvironment.Report::error), b.reports.toString()); }

    private String last(String dev) {
        List<String> l = b.lines(dev);
        return l.isEmpty() ? "" : l.get(l.size() - 1);
    }

    /** Share of 200 samples, 37.1 µs apart, at which the pin is above half of 3.3 V. */
    private double duty(String id, String pin) {
        int high = 0;
        for (int i = 0; i < 200; i++) {
            b.runMs(0.0371);
            if (b.v(id, pin) > 1.65) high++;
        }
        return high / 200.0;
    }

    private static Bench esp(String staticSrc, String dynamicSrc, String active) {
        return new Bench().board("U1", ArduinoBoard.TYPE_ESP32, 0, 0, staticSrc, dynamicSrc, active)
                .part("G", "GROUND", 0, 400).net("GND", "U1.GND", "G.GND");
    }

    // ------------------------------------------------------------------ Module I/II — ESP32 and Uno

    /** Arduino map() with long arithmetic, then constrain(), as the Exp 1 dynamic program computes it. */
    static int exp1Duty(int raw) {
        if (raw <= 2600) return 0;
        long m = (long) (raw - 2600) * (255 - 120) / (4095 - 2600) + 120;
        return (int) Math.max(0, Math.min(255, m));
    }

    @Test void exp01PwmStaticAndMapDynamic() {
        // Static: 191/255 (75 %) for 5 s, then off for 5 s
        b = esp(shipped("exp01_static.ino"), null, "static").start().runMs(100);
        noErrors();
        assertEquals(191 / 256.0, duty("U1", "GPIO25"), 0.08, "75 % duty during the 5 s ON phase");
        b.runMs(5000);
        assertEquals(0, duty("U1", "GPIO25"), "pump off for the next 5 s");
        b.runMs(5000);
        assertEquals(191 / 256.0, duty("U1", "GPIO25"), 0.08, "and on again");

        // Dynamic: the printed PWM value is map(ADC, 2600, 4095, 120, 255) for the printed ADC value
        restart(esp(null, shipped("exp01_dynamic.ino"), "dynamic")
                .part("S1", "SOIL_MOISTURE", -300, 0, "moisture", "100")
                .net("V33", "U1.3V3", "S1.VCC").net("SOIL", "S1.AO", "U1.GPIO34").net("GND", "S1.GND").start());
        Pattern line = Pattern.compile("ADC: (\\d+) \\| Pump PWM: (\\d+)");
        // moisture → expected ADC from the sensor model: AO = 3.3 V × (0.85 − 0.55 m), 12-bit over 3.3 V
        for (int moisture : new int[]{100, 60, 20, 0}) {
            b.engine.setProperty("S1", "moisture", String.valueOf(moisture));
            b.runMs(450);
            Matcher m = line.matcher(last("U1"));
            assertTrue(m.matches(), last("U1"));
            int raw = Integer.parseInt(m.group(1)), pwm = Integer.parseInt(m.group(2));
            double expectRaw = (0.85 - 0.55 * moisture / 100.0) * 4095;
            assertEquals(expectRaw, raw, 60, "ADC at " + moisture + " % moisture");
            assertEquals(exp1Duty(raw), pwm, "map() result for ADC " + raw);
            assertEquals(pwm / 256.0, duty("U1", "GPIO25"), 0.08, "pin duty matches the printed PWM " + pwm);
        }
        assertEquals(199, exp1Duty(3481), "hand calculation: dry soil (0 %) → (881 × 135) / 1495 + 120 = 199");
        assertEquals(0, exp1Duty(1228), "wet soil stays below the threshold");
    }

    @Test void exp02SoftCycleStaticAndIsrDynamic() {
        b = esp(shipped("exp02_static.ino"), null, "static").start().runMs(500);
        noErrors();
        assertTrue(b.v("U1", "GPIO19") > 3.0 && b.v("U1", "GPIO18") < 0.5, "status LED on for 1 s");
        b.runMs(700);
        assertTrue(b.v("U1", "GPIO18") > 3.0 && b.v("U1", "GPIO19") < 0.5, "then the alarm check for 0.5 s");
        b.runMs(600);
        assertTrue(b.v("U1", "GPIO19") > 3.0 && b.v("U1", "GPIO18") < 0.5, "cycle repeats every 1.5 s");
        assertEquals(List.of("[LOG] Normal telemetry cycle...", "[TEST] Simulated alarm check...", "[LOG] Normal telemetry cycle..."), b.lines("U1"));

        restart(esp(null, shipped("exp02_dynamic.ino"), "dynamic")
                .part("SW1", "PUSH_BUTTON", 300, 100)
                .part("R1", "RESISTOR", 300, -100, "resistance", "220").part("D1", "LED", 450, -100, "color", "red")
                .net("BTN", "U1.GPIO4", "SW1.1").net("ALARM", "U1.GPIO18", "R1.1").net("A1", "R1.2", "D1.A")
                .net("GND", "SW1.2", "D1.K").start().runMs(1500));
        ArduinoBoardModel m = b.board("U1");
        assertEquals(0, m.mcu().interruptCount());
        b.engine.press("SW1", true);                       // pressed while loop() sits in delay(1000)
        b.runMs(1);
        assertEquals(1, m.mcu().interruptCount(), "the ISR runs at once, preempting delay()");
        b.engine.press("SW1", false);
        b.runMs(700);
        String handled = b.lines("U1").stream().filter(l -> l.startsWith("[HARD RT] Fault handled! Latency: ")).findFirst().orElseThrow(() -> new AssertionError(b.lines("U1").toString()));
        long latency = Long.parseLong(handled.replaceAll("\\D+", ""));
        // pressed 0.5 s into the 1 s delay: loop() notices the flag when the delay ends, about 0.5 s later
        assertTrue(latency > 400_000 && latency < 600_000, "latency reported in µs: " + handled);
        assertTrue(b.v("U1", "GPIO18") > 3.0, "alarm LED on");
    }

    @Test void exp03RamResetsButNvsSurvivesPowerCycle() {
        b = esp(shipped("exp03_static.ino"), null, "static").start().runMs(4500);
        noErrors();
        assertEquals(List.of("Booted. Initial RAM Energy Value: 100", "Updated RAM Energy Value: 110",
                "Updated RAM Energy Value: 120", "Updated RAM Energy Value: 130"), b.lines("U1"));
        b.board("U1").powerCycle(b.engine.now(), 500_000_000L);
        b.engine.markDirty();
        b.runMs(1000);
        List<String> l = b.lines("U1");
        assertEquals("Booted. Initial RAM Energy Value: 100", l.get(4), "RAM value lost on power loss: " + l);
        assertEquals("Updated RAM Energy Value: 110", l.get(5));

        restart(esp(null, shipped("exp03_dynamic.ino"), "dynamic")
                .part("RV1", "POTENTIOMETER", -300, 0, "position", "100").part("SW1", "PUSH_BUTTON", -300, 200)
                .net("LOAD", "U1.GPIO35", "RV1.W").net("V33", "U1.3V3", "RV1.B").net("BTN", "U1.GPIO5", "SW1.1")
                .net("GND", "RV1.A", "SW1.2").start().runMs(3200));
        noErrors();
        ArduinoBoardModel m = b.board("U1");
        b.engine.press("SW1", true);
        b.runMs(1100);
        b.engine.press("SW1", false);
        b.runMs(600);
        assertTrue(b.lines("U1").contains("[NVM] Saved state to Flash!"), b.lines("U1").toString());
        float saved = Float.parseFloat(m.nvs().get("meter_cfg", "energy_kwh").value);
        assertTrue(saved > 0, "energy saved to NVS");
        m.powerCycle(b.engine.now(), 500_000_000L);
        b.engine.markDirty();
        b.runMs(700);
        List<String> recov = b.lines("U1").stream().filter(s -> s.startsWith("Power-On Recovery")).toList();
        assertEquals(2, recov.size(), b.lines("U1").toString());
        assertEquals(String.format("Power-On Recovery -> Restored Energy: %.2f kWh", saved), recov.get(1), "restored from NVS after the power cycle");
    }

    @Test void exp04JsonStaticAndTimerAlertDynamic() {
        b = esp(shipped("exp04_static.ino"), null, "static").start().runMs(3500);
        noErrors();
        List<String> l = b.lines("U1");
        assertEquals(4, l.size(), "one frame per second: " + l);
        for (String s : l) assertEquals("{\"node\":\"CS-01\",\"temp_c\":4.50,\"hum_pct\":82.00,\"status\":\"OK\"}", s);

        restart(esp(null, shipped("exp04_dynamic.ino"), "dynamic")
                .part("T1", "TMP36", -300, 0, "temperature", "5")
                .part("R1", "RESISTOR", 300, 0, "resistance", "220").part("D1", "LED", 450, 0, "color", "red")
                .net("V33", "U1.3V3", "T1.+VS").net("TEMP", "T1.VOUT", "U1.GPIO34").net("AL", "U1.GPIO13", "R1.1").net("A", "R1.2", "D1.A")
                .net("GND", "T1.GND", "D1.K").start().runMs(5500));
        noErrors();
        Pattern frame = Pattern.compile("\\{\"node\":\"CS-01\",\"temp_c\":(-?\\d+\\.\\d\\d),\"alert\":(true|false)}");
        List<String> cold = b.lines("U1");
        assertEquals(5, cold.size(), "1 Hz hardware-timer frames: " + cold);
        Matcher c = frame.matcher(cold.get(4));
        assertTrue(c.matches(), cold.get(4));
        assertEquals(5.0, Double.parseDouble(c.group(1)), 0.3, "TMP36: T = (V − 0.5) × 100");
        assertEquals("false", c.group(2));
        assertTrue(b.v("U1", "GPIO13") < 0.5, "no alert at 5 °C");
        b.engine.setProperty("T1", "temperature", "8.6");
        b.runMs(2000);
        Matcher w = frame.matcher(last("U1"));
        assertTrue(w.matches(), last("U1"));
        assertTrue(Double.parseDouble(w.group(1)) > 8.0, last("U1"));
        assertEquals("true", w.group(2), "alert above 8.0 °C");
        assertTrue(b.v("U1", "GPIO13") > 3.0, "alert LED on");
        b.engine.setProperty("T1", "temperature", "7.0");
        b.runMs(2000);
        assertTrue(last("U1").endsWith("\"alert\":false}"), "alert clears below 8.0 °C: " + last("U1"));
    }

    /** Exp 5 figure: ESP32 master, Uno slave 0x08, 4.7 kΩ pull-ups to 3.3 V, zone LEDs on D8/D9. */
    private static Bench exp5(String master, String active, boolean withSlave) {
        Bench x = new Bench()
                .board("U1", ArduinoBoard.TYPE_ESP32, 0, 0, master, master, active)
                .part("R1", "RESISTOR", 300, -200, "resistance", "4.7k").part("R2", "RESISTOR", 300, -100, "resistance", "4.7k")
                .part("R3", "RESISTOR", 900, -100, "resistance", "220").part("R4", "RESISTOR", 900, 0, "resistance", "220")
                .part("D1", "LED", 1040, -100, "color", "red").part("D2", "LED", 1040, 0, "color", "green")
                .part("G", "GROUND", 1200, 300);
        if (withSlave) x.board("U2", ArduinoBoard.TYPE_UNO, 600, 0, shipped("exp05_slave.ino"), shipped("exp05_slave.ino"), "static");
        x.net("SDA", withSlave ? new String[]{"U1.GPIO21", "R1.1", "U2.A4"} : new String[]{"U1.GPIO21", "R1.1"})
                .net("SCL", withSlave ? new String[]{"U1.GPIO22", "R2.1", "U2.A5"} : new String[]{"U1.GPIO22", "R2.1"})
                .net("P3V3", "U1.3V3", "R1.2", "R2.2");
        if (withSlave) x.net("Z1", "U2.D8", "R3.1").net("Z2", "U2.D9", "R4.1").net("GND", "U1.GND", "U2.GND", "G.GND", "D1.K", "D2.K");
        else x.net("GND", "U1.GND", "G.GND", "D1.K", "D2.K");
        return x.net("A1", "R3.2", "D1.A").net("A2", "R4.2", "D2.A").start();
    }

    private String zones() { return (b.v("U2", "D8") > 4.0 ? "1" : "0") + (b.v("U2", "D9") > 4.0 ? "1" : "0"); }

    @Test void exp05I2cZonesAckAndNack() {
        // Static: patterns 0b01, 0b10, 0b11, 0b00, one per second
        b = exp5(shipped("exp05_static.ino"), "static", true);
        List<String> seen = new ArrayList<>();
        for (int s = 0; s < 4; s++) {
            b.runMs(500);
            seen.add(zones());
            b.runMs(500);
        }
        noErrors();
        assertEquals(List.of("10", "01", "11", "00"), seen, "D8 = bit 0, D9 = bit 1");

        // Dynamic: zone commands from the Serial Monitor, ACK status 0 with the slave …
        restart(exp5(shipped("exp05_dynamic.ino"), "dynamic", true).runMs(100));
        assertTrue(b.env.serial().send("U1", 0, "3"));
        b.runMs(1600);                                      // parseInt waits 1 s for more digits
        assertTrue(b.lines("U1").contains("Sent 0x03 to Slave 0x08 -> ACK Status: 0"), b.lines("U1").toString());
        assertEquals("11", zones());
        b.env.serial().send("U1", 0, "2");
        b.runMs(1600);
        assertTrue(b.lines("U1").contains("Sent 0x02 to Slave 0x08 -> ACK Status: 0"), b.lines("U1").toString());
        assertEquals("01", zones());
        // … and NACK (status 2: address not acknowledged) without it
        restart(exp5(shipped("exp05_dynamic.ino"), "dynamic", false).runMs(100));
        b.env.serial().send("U1", 0, "1");
        b.runMs(1600);
        assertTrue(b.lines("U1").contains("Sent 0x01 to Slave 0x08 -> ACK Status: 2"), b.lines("U1").toString());
    }

    private static List<VirtualNetwork.Entry> publishes(VirtualNetwork n) {
        return n.log().stream().filter(e -> e.kind() == VirtualNetwork.Kind.PUBLISH && e.topic().equals("fleet/asset_01/telemetry")).toList();
    }

    @Test void exp06MockPublishStaticAndMqttDynamic() {
        b = esp(shipped("exp06_static.ino"), null, "static").start().runMs(5000);
        noErrors();
        assertEquals(3, b.lines("U1").size(), "mock publish every 2 s");
        for (String s : b.lines("U1"))
            assertEquals("[MOCK MQTT PUB] Topic: fleet/asset_01/telemetry | Payload: {\"lat\":11.0168,\"lon\":76.9558,\"bat\":98}", s);

        restart(esp(null, shipped("exp06_dynamic.ino"), "dynamic")
                .part("R1", "RESISTOR", -300, -100, "resistance", "100k").part("R2", "RESISTOR", -300, 100, "resistance", "100k")
                .part("V1", "DC_SUPPLY", -500, 0, "voltage", "3.7")
                .part("R3", "RESISTOR", 300, 0, "resistance", "220").part("D1", "LED", 400, 100)
                .net("BAT", "V1.+", "R1.1").net("SENSE", "R1.2", "R2.1", "U1.GPIO34").net("LED", "U1.GPIO2", "R3.1").net("A", "R3.2", "D1.A")
                .net("GND", "V1.-", "R2.2", "D1.K").start().runMs(10400));
        noErrors();
        VirtualNetwork net = b.env.network();
        List<VirtualNetwork.Entry> pubs = publishes(net);
        assertEquals(3, pubs.size(), pubs.toString());
        for (int i = 1; i < pubs.size(); i++)
            assertEquals(3.0, (pubs.get(i).timeNs() - pubs.get(i - 1).timeNs()) / 1e9, 0.01, "publish every 3 s");
        assertEquals("{\"bat_adc\":2296,\"uptime_s\":1}", pubs.get(0).payload(), "3.7 V / 2 = 1.85 V on GPIO34 → 2296");
        net.setLinkUp(false);
        b.runMs(7500);
        int during = publishes(net).size();
        assertTrue(b.v("U1", "GPIO2") < 0.5, "link LED off while the broker is unreachable");
        net.setLinkUp(true);
        b.runMs(9000);
        assertTrue(b.v("U1", "GPIO2") > 3.0, "reconnected");
        assertTrue(publishes(net).size() >= during + 2, "publishing resumed after the drop");
        assertEquals(2, net.log().stream().filter(e -> e.kind() == VirtualNetwork.Kind.CONNECT).count(), "one reconnect");
    }

    // ------------------------------------------------------------------ Module III — ARM7TDMI / LPC2148

    private Lpc2148BoardModel arm() { return (Lpc2148BoardModel) b.engine.model("U1"); }

    private static Bench armBoard(String type, String staticName, String staticSrc, String dynamicName, String dynamicSrc, String active, String... kv) {
        return new Bench().boardFiles("U1", type, 0, 0, staticName, staticSrc, dynamicName, dynamicSrc, active, kv)
                .part("G", "GROUND", 300, 300).net("GND", "U1.GND", "G.GND");
    }

    @Test void exp07MacFlagsStaticAndInlineDynamic() {
        b = armBoard(Lpc2148Board.TYPE_ARM7, "exp07_static.s", shipped("exp07_static.s"), null, null, "static", "entry", "mac_static_test").start().runMs(1);
        noErrors();
        ArmCore core = arm().core();
        assertEquals(76, core.reg(4), "R4 = 76");
        assertEquals(0, core.reg(5), "R5 = 0");
        assertEquals("N0 Z1 C1 V0", ArmCore.flags(core.cpsr()).substring(0, 11));

        restart(armBoard(Lpc2148Board.TYPE_ARM7, "exp07_static.s", shipped("exp07_static.s"), "exp07_dynamic.c", shipped("exp07_dynamic.c"), "dynamic").start().runMs(5));
        noErrors();
        assertEquals(List.of("Filtered MAC Output: 125"), b.lines("U1"));
    }

    @Test void exp08OffsetsStaticAndPostIndexDynamic() {
        b = armBoard(Lpc2148Board.TYPE_ARM7, "exp08_static.s", shipped("exp08_static.s"), null, null, "static",
                "entry", "static_offset_copy", "args", "0x40000100, 0x40000200", "memInit", "0x40000100: 100 200").start().runMs(1);
        noErrors();
        assertEquals(0x40000100, arm().core().reg(0), "immediate offsets leave the base registers alone");
        assertEquals(0x40000200, arm().core().reg(1));
        assertEquals(110, (int) arm().lpc().peek(0x40000200L, 4));
        assertEquals(210, (int) arm().lpc().peek(0x40000204L, 4));

        for (int n : new int[]{4, 7}) {
            restart(armBoard(Lpc2148Board.TYPE_ARM7, "exp08_dynamic.s", shipped("exp08_dynamic.s"), null, null, "static",
                    "entry", "dynamic_buffer_scale", "args", "0x40000100, 0x40000200, " + n + ", 2",
                    "memInit", "0x40000100: 10 20 30 40 50 60 70").start().runMs(1));
            noErrors();
            assertEquals(0x40000100 + 4 * n, arm().core().reg(0), "R0 advances by 4 × N (N = " + n + ")");
            assertEquals(0x40000200 + 4 * n, arm().core().reg(1), "R1 advances by 4 × N");
            assertEquals(20 * n, (int) arm().lpc().peek(0x40000200L + 4L * (n - 1), 4), "last element scaled by 2");
        }
    }

    @Test void exp09SwiModesStaticAndIrqDynamic() {
        b = armBoard(Lpc2148Board.TYPE_ARM7, "exp09_static.s", shipped("exp09_static.s"), null, null, "static").start().runMs(1);
        noErrors();
        ArmCore core = arm().core();
        assertEquals(0x56, core.reg(0), "R0 0x55 → 0x56");
        assertEquals(0x10, core.reg(1), "MRS R1, SPSR read the User CPSR inside the handler");
        assertEquals(0x00000010, core.spsr(ArmCore.SVC), "SPSR_svc = 0x00000010: SWI entered Supervisor mode (0x13)");
        assertEquals(ArmCore.USR, core.mode(), "MOVS PC, LR returned cleanly to User mode (0x10)");
        assertTrue(arm().statusText().startsWith("Waiting (B .)"), arm().statusText());

        restart(armBoard(Lpc2148Board.TYPE_LPC2148, "exp09_static.c", "int main(void){while(1){}}", "exp09_dynamic.c", shipped("exp09_dynamic.c"), "dynamic").start().runMs(5));
        noErrors();
        assertEquals(0, irqCount());
        // the manual leaves EXTMODE at its reset value (level-sensitive): the IRQ repeats while the button is held and stops on release
        long before = 0;
        for (int press = 1; press <= 3; press++) {
            b.engine.press("U1", true);
            b.runMs(0.02);
            b.engine.press("U1", false);
            b.runMs(3);
            long now = irqCount();
            assertTrue(now > before, "EINT0 press " + press + " increments irq_event_count: " + before + " -> " + now);
            b.runMs(3);
            assertEquals(now, irqCount(), "no IRQs once the button is released");
            before = now;
        }
    }

    private long irqCount() {
        var v = arm().program().globals().stream().filter(x -> x.name.equals("irq_event_count")).findFirst().orElseThrow();
        return arm().lpc().peek(v.address, 4);
    }

    @Test void exp11ChaserStaticAndSwitchesDynamic() {
        b = armBoard(Lpc2148Board.TYPE_LPC2148, "exp11_static.c", shipped("exp11_static.c"), null, null, "static");
        for (int k = 0; k < 4; k++)
            b.part("R" + k, "RESISTOR", 400, -100 + 60 * k, "resistance", "220").part("D" + k, "LED", 500, -100 + 60 * k)
                    .net("O" + k, "U1.P0." + (8 + k), "R" + k + ".1").net("A" + k, "R" + k + ".2", "D" + k + ".A").net("GND", "D" + k + ".K");
        b.start();
        List<Integer> order = new ArrayList<>();
        int lastOn = -1;
        for (int t = 0; t < 2200; t += 10) {
            b.runMs(10);
            int on = -1;
            for (int k = 0; k < 4; k++) if (b.v("U1", "P0." + (8 + k)) > 2.5) on = k;
            if (on >= 0 && on != lastOn) { order.add(on); lastOn = on; }
        }
        noErrors();
        assertTrue(order.size() >= 5, order.toString());
        for (int i = 0; i < order.size(); i++) assertEquals(i % 4, order.get(i), "chaser P0.8 → P0.11: " + order);

        restart(armBoard(Lpc2148Board.TYPE_LPC2148, "exp11_dynamic.c", shipped("exp11_dynamic.c"), null, null, "static")
                .part("SW", "SWITCH_ARRAY4", -400, 0).net("GND", "SW.COM"));
        for (int k = 0; k < 4; k++) {
            b.part("P" + k, "RESISTOR", -250, -100 + 60 * k, "resistance", "10k").net("S" + k, "U1.P0." + k, "SW.K" + (k + 1), "P" + k + ".1").net("V33", "P" + k + ".2", "U1.3V3");
            b.part("R" + k, "RESISTOR", 400, -100 + 60 * k, "resistance", "220").part("D" + k, "LED", 500, -100 + 60 * k)
                    .net("O" + k, "U1.P0." + (8 + k), "R" + k + ".1").net("A" + k, "R" + k + ".2", "D" + k + ".A").net("GND", "D" + k + ".K");
        }
        b.start().runMs(2);
        noErrors();
        // each switch k (P0.k, active low) lights only its own LED (P0.(8+k))
        for (int k = 0; k < 4; k++) {
            b.engine.setProperty("SW", "k" + (k + 1), "true");
            b.runMs(2);
            for (int j = 0; j < 4; j++) {
                double share = highShare(8 + j);
                if (j == k) assertTrue(share > 0.5, "switch " + (k + 1) + " → LED P0." + (8 + j) + ": " + share);
                else assertTrue(share < 0.1, "switch " + (k + 1) + " leaves LED P0." + (8 + j) + " off: " + share);
            }
            b.engine.setProperty("SW", "k" + (k + 1), "false");
        }
    }

    /** Share of time the pin is HIGH (the manual's loop clears and re-sets the LEDs each pass). */
    private double highShare(int pin) {
        int high = 0, n = 60;
        for (int i = 0; i < n; i++) {
            b.runMs(0.0137);
            if (b.v("U1", "P0." + pin) > 2.5) high++;
        }
        return high / (double) n;
    }

    // ------------------------------------------------------------------ Module IV — VHDL on the FPGA board

    private FpgaBoardModel fpga() { return (FpgaBoardModel) b.engine.model("F1"); }

    /** Lit lamps: R (LED2), Y (LED1), G (LED0). */
    private String lamp() { return (fpga().led(2) ? "R" : "") + (fpga().led(1) ? "Y" : "") + (fpga().led(0) ? "G" : ""); }

    @Test void exp10DecoderStaticAndFsmDynamic() {
        // Static decoder: state_code(0) → SW1, state_code(1) → SW2 (automatic map); lights(2..0) → LED2..LED0
        b = new Bench().boardFiles("F1", FpgaBoard.TYPE, 0, 0, "exp10_static.vhd", shipped("exp10_static.vhd"), null, null, "static")
                .part("G", "GROUND", 300, 300).net("GND", "F1.GND", "G.GND").start().runMs(1);
        noErrors();
        String[][] table = {{"false", "false", "R"}, {"true", "false", "Y"}, {"false", "true", "G"}, {"true", "true", "R"}};
        for (String[] row : table) {
            b.engine.setProperty("F1", "sw1", row[0]);
            b.engine.setProperty("F1", "sw2", row[1]);
            b.runMs(1);
            assertEquals(row[2], lamp(), "state_code " + (row[1].equals("true") ? 1 : 0) + (row[0].equals("true") ? 1 : 0));
        }

        restart(new Bench().boardFiles("F1", FpgaBoard.TYPE, 0, 0, "exp10_static.vhd", "", "exp10_dynamic.vhd", shipped("exp10_dynamic.vhd"), "dynamic", "clock", "10 Hz")
                .part("G", "GROUND", 300, 300).net("GND", "F1.GND", "G.GND").start().runMs(250));
        noErrors();
        assertEquals("R", lamp(), "no car: red");
        b.engine.setProperty("F1", "sw1", "true");             // car_sensor
        List<String> seq = new ArrayList<>();
        for (int i = 0; i < 40; i++) {
            b.runMs(25);
            String l = lamp();
            if (seq.isEmpty() || !seq.get(seq.size() - 1).equals(l)) seq.add(l);
        }
        assertTrue(seq.size() >= 4, seq.toString());
        assertEquals(List.of("R", "G", "Y", "R"), seq.subList(0, 4), "R → G → Y → R");
        b.engine.setProperty("F1", "sw0", "true");             // rst
        b.runMs(1);
        assertEquals("R", lamp(), "reset forces red");
    }

    private static Bench exp12(int pulses) {
        Bench x = new Bench()
                .boardFiles("F1", FpgaBoard.TYPE, 0, 0, "exp12_static.vhd", shipped("exp12_static.vhd"), null, null, "static", "pins", "pulse_in=IO8")
                .board("U1", ArduinoBoard.TYPE_ESP32, 600, 0, null, shipped("exp12_dynamic.ino"), "dynamic")
                .part("P1", "PULSE_GEN", -300, 200, "frequency", "200", "count", String.valueOf(pulses))
                .part("G", "GROUND", 300, 400)
                .net("PULSE", "P1.OUT", "F1.IO8").net("GND", "F1.GND", "U1.GND", "P1.GND", "G.GND");
        int[] gpio = {16, 17, 18, 19, 23};
        for (int i = 0; i < 5; i++) x.net("B" + i, "F1.IO" + i, "U1.GPIO" + gpio[i]);
        return x.start();
    }

    @Test void exp12CounterWrapsAndMcuReadsIt() {
        for (int pulses : new int[]{5, 14, 15, 16}) {
            restart(exp12(pulses).runMs(600));
            noErrors();
            int expect = pulses % 16;
            assertEquals(String.format("%4s", Integer.toBinaryString(expect)).replace(' ', '0'), fpga().sim().text("count_out"), pulses + " pulses");
            assertEquals("FPGA Hardware Count: " + expect + " | Overflow Flag: " + (expect == 15 ? 1 : 0), last("U1"),
                    pulses + " pulses: ovf only at 15, the 16th wraps to 0; the ESP32 reads the FPGA's value");
        }
    }

    // ------------------------------------------------------------------ Module V — TinyML

    @Test void exp13CorrectedVectorStaticAndRmsDynamic() {
        b = esp(shipped("exp13_static.ino"), null, "static").start().runMs(20);
        noErrors();
        assertEquals(List.of("Normalized Feature Window: [-0.269, -0.119, 0.131, -0.469, 0.631, 0.381, -0.319, 0.031]"), b.lines("U1"),
                "mean 107.375: the corrected vector (the manual prints -0.369, -0.219, …)");

        restart(esp(null, shipped("exp13_dynamic.ino"), "dynamic")
                .part("S1", "VIBRATION", -300, 0, "amplitude", "2", "noise", "0", "frequency", "25")
                .net("V33", "U1.3V3", "S1.VCC").net("VIB", "S1.AO", "U1.GPIO34").net("GND", "S1.GND").start().runMs(700));
        noErrors();
        double calm = rms(b.lines("U1").get(0));
        b.engine.setProperty("S1", "amplitude", "80");
        b.runMs(700);
        double shaken = rms(last("U1"));
        assertTrue(calm < 0.03, "at rest: " + calm);
        assertTrue(shaken > 0.4, "shaking raises the RMS feature: " + shaken);
    }

    private static double rms(String line) { return Double.parseDouble(line.substring(line.lastIndexOf(':') + 1).trim()); }

    @Test void exp14QuantizerStaticAndInt8Dynamic() {
        // Static (Python/TensorFlow): EmbedLab's Mini quantizer mirrors the script's network and converter settings
        String py = shipped("exp14_static.py");
        for (String s : new String[]{"(200, 2)", "> 0.5", "Dense(8, activation='relu')", "Dense(2, activation='softmax')", "range(50)",
                "TFLITE_BUILTINS_INT8", "inference_input_type = tf.int8"})
            assertTrue(py.contains(s), "the Mini quantizer models " + s);
        Matcher ep = Pattern.compile("epochs=(\\d+)").matcher(py);
        assertTrue(ep.find());
        MiniQuantizer.Result r = new MiniQuantizer(42).run(Integer.parseInt(ep.group(1)));
        assertEquals(72, r.rawBytes(), "16 + 16 int8 weights, 8 + 2 int32 biases");
        assertTrue(r.agreement() >= 0.9, "int8 inference agrees with float: " + r.agreement());
        assertEquals(-128, r.output().zeroPoint());
        assertEquals(1.0 / 256, r.output().scale(), 1e-12);

        // Dynamic: full-scale inputs quantize to 127 and −128 (after the clamp)
        restart(esp(null, shipped("exp14_dynamic.ino"), "dynamic").net("V33", "U1.3V3", "U1.GPIO34").net("GND", "U1.GPIO35").start().runMs(50));
        noErrors();
        String line = b.lines("U1").get(0);
        assertTrue(line.startsWith("Quantized Input: [127, -128] | Output Score: 110 | Latency: "), "quantize(1.0) = 127, quantize(−1.0) = −128: " + line);
        assertEquals(127, MiniQuantizer.quantizeInput(1.0, 0.007843, 0));
        assertEquals(-128, MiniQuantizer.quantizeInput(-1.0, 0.007843, 0));
    }

    @Test void exp15AlarmAtFrame5StaticAndLatchDynamic() {
        b = esp(shipped("exp15_static.ino"), null, "static").start().runMs(60);
        noErrors();
        List<String> l = b.lines("U1");
        assertEquals(6, l.size(), l.toString());
        for (int i = 0; i < 6; i++) assertEquals(i == 5, l.get(i).endsWith("Alarm: TRIGGERED"), "alarm at frame 5 only: " + l.get(i));

        restart(esp(null, shipped("exp15_dynamic.ino"), "dynamic")
                .part("S1", "VIBRATION", -300, 0, "amplitude", "0", "noise", "0", "frequency", "25").part("SW", "PUSH_BUTTON", -300, 250)
                .net("V33", "U1.3V3", "S1.VCC").net("VIB", "S1.AO", "U1.GPIO34").net("ACK", "U1.GPIO4", "SW.1").net("GND", "S1.GND", "SW.2")
                .start().runMs(600));
        noErrors();
        assertTrue(b.v("U1", "GPIO18") < 0.5, "quiet machine: no alarm");
        b.engine.setProperty("S1", "amplitude", "100");
        b.runMs(800);
        assertTrue(b.v("U1", "GPIO18") > 3.0 && b.v("U1", "GPIO19") > 3.0, "LED and buzzer latch after three fault windows");
        b.engine.setProperty("S1", "amplitude", "0");
        b.runMs(600);
        assertTrue(b.v("U1", "GPIO18") > 3.0, "the alarm stays latched");
        b.engine.press("SW", true);
        b.runMs(250);
        b.engine.press("SW", false);
        b.runMs(200);
        assertTrue(b.v("U1", "GPIO18") < 0.5, "ACK resets the latch");
    }

    /** Every shipped program is exercised above (the Exp 5 slave with the master, the Exp 14 script via the Mini quantizer). */
    @Test void everyShippedProgramIsCovered() throws IOException {
        String self = Files.readString(Path.of("src", "test", "java", "com", "embedlab", "workspace", "sim", "ManualAccuracyTest.java"));
        try (var files = Files.list(CODE)) {
            List<String> missing = files.map(p -> p.getFileName().toString()).filter(n -> !self.contains("shipped(\"" + n + "\")")).toList();
            assertTrue(missing.isEmpty(), "no accuracy check for " + missing);
        }
        try (var files = Files.list(CODE)) {
            assertEquals(31, files.count(), "15 experiments × Static/Dynamic + the Exp 5 slave");
        }
    }
}
