package com.embedlab.workspace.sim;

import com.embedlab.clang.ast.Ast;
import com.embedlab.mcu.Nvs;
import com.embedlab.workspace.boards.ArduinoBoard;
import com.embedlab.workspace.boards.ArduinoBoardModel;
import com.embedlab.workspace.io.PracticalIO;
import com.embedlab.workspace.model.Practical;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/** Exp 3: a value saved with Preferences survives a power cycle (and the practical file); RAM does not. */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
class NvsPowerCycleTest {

    static final String EXP3_DYNAMIC = """
            #include <Preferences.h>
            Preferences nvm;
            const int LOAD_PIN = 35;
            const int SAVE_BTN = 5;
            const int LED_PIN = 2;
            float cumulativeEnergy = 0.0;
            void setup() {
              Serial.begin(115200);
              pinMode(SAVE_BTN, INPUT_PULLUP);
              pinMode(LED_PIN, OUTPUT);
              nvm.begin("meter_cfg", false);
              cumulativeEnergy = nvm.getFloat("energy_kwh", 0.0);
              Serial.printf("Power-On Recovery -> Restored Energy: %.2f kWh\\n", cumulativeEnergy);
            }
            void loop() {
              float instantPower = (analogRead(LOAD_PIN) / 4095.0) * 5.0;
              cumulativeEnergy += (instantPower / 3600.0);
              Serial.printf("Load: %.2f kW | Cumulative: %.4f kWh\\n", instantPower, cumulativeEnergy);
              if (digitalRead(SAVE_BTN) == LOW) {
                nvm.putFloat("energy_kwh", cumulativeEnergy);
                digitalWrite(LED_PIN, HIGH);
                Serial.println("[NVM] Saved state to Flash!");
                delay(500);
                digitalWrite(LED_PIN, LOW);
              }
              delay(1000);
            }
            """;

    private Bench b;

    @AfterEach void stop() { if (b != null) b.stop(); }

    private static float global(ArduinoBoardModel m, String name) {
        Ast.Var v = m.program().globals().stream().filter(x -> x.name.equals(name)).findFirst().orElseThrow();
        return Float.intBitsToFloat((int) m.mcu().read(v.address, 4));
    }

    private Bench build() {
        return new Bench()
                .board("U1", ArduinoBoard.TYPE_ESP32, 0, 0, null, EXP3_DYNAMIC, "dynamic")
                .part("RV1", "POTENTIOMETER", -300, 0, "position", "100")
                .part("SW1", "PUSH_BUTTON", -300, 200)
                .part("G", "GROUND", -400, 300)
                .net("LOAD", "U1.GPIO35", "RV1.W").net("V33", "U1.3V3", "RV1.B").net("BTN", "U1.GPIO5", "SW1.1")
                .net("GND", "U1.GND", "RV1.A", "SW1.2", "G.GND");
    }

    @Test void savedEnergySurvivesPowerCycleAndFile() throws Exception {
        b = build().start().runMs(3200);
        ArduinoBoardModel m = b.board("U1");
        assertTrue(b.reports.stream().noneMatch(SimEnvironment.Report::error), b.reports.toString());
        assertTrue(b.lines("U1").get(0).startsWith("Power-On Recovery -> Restored Energy: 0.00"), b.lines("U1").toString());
        b.engine.press("SW1", true);
        b.runMs(1100);
        b.engine.press("SW1", false);
        b.runMs(600);
        assertTrue(b.lines("U1").contains("[NVM] Saved state to Flash!"), b.lines("U1").toString());
        Nvs.Entry e = m.nvs().get("meter_cfg", "energy_kwh");
        assertNotNull(e);
        assertEquals("float", e.type);
        float saved = Float.parseFloat(e.value);
        assertTrue(saved > 0.004 && saved < 0.01, "≈ 4–5 s at 5 kW: " + saved);
        b.runMs(1200);
        assertTrue(global(m, "cumulativeEnergy") > saved, "RAM value keeps growing after the save");

        b.engine.model("U1");
        ((ArduinoBoardModel) b.engine.model("U1")).powerCycle(b.engine.now(), 500_000_000L);
        b.engine.markDirty();
        b.runMs(300);
        assertEquals("Power off", m.statusText());
        assertTrue(b.v("U1", "3V3") < 0.1, "the board's 3V3 output is dead while unpowered");
        b.runMs(600);
        // restored from NVS (not from RAM), then loop() has already added one second at 5 kW
        assertEquals(saved + 5.0 / 3600, global(m, "cumulativeEnergy"), 1e-4, "restored from NVS, not from RAM");
        List<String> out = b.lines("U1");
        assertEquals(2, out.stream().filter(l -> l.startsWith("Power-On Recovery")).count());

        // the NVS image is part of the practical file
        Path f = Path.of("target", "test-practicals", "exp3-nvs.embl");
        PracticalIO.save(b.p, f, null);
        Practical back = PracticalIO.load(f).practical();
        assertEquals(e.value, back.nvs.get("U1").get("meter_cfg", "energy_kwh").value);
    }

    @Test void softResetRestartsProgramWithRamCleared() {
        b = new Bench().board("U1", ArduinoBoard.TYPE_ESP32, 0, 0, """
                int volatileEnergyUnits = 100; // Stored in SRAM; resets on power loss
                void setup() {
                  Serial.begin(115200);
                  Serial.printf("Booted. Initial RAM Energy Value: %d\\n", volatileEnergyUnits);
                }
                void loop() {
                  volatileEnergyUnits += 10;
                  Serial.printf("Updated RAM Energy Value: %d\\n", volatileEnergyUnits);
                  delay(2000);
                }
                """, null, "static").part("G", "GROUND", -200, 200).net("GND", "U1.GND", "G.GND").start().runMs(4100);
        ((ArduinoBoardModel) b.engine.model("U1")).softReset(b.engine.now());
        b.engine.markDirty();
        b.runMs(100);
        List<String> out = b.lines("U1");
        assertEquals("Booted. Initial RAM Energy Value: 100", out.get(4), out.toString());
        assertEquals("Updated RAM Energy Value: 110", out.get(5));
    }
}
