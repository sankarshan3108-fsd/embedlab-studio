package com.embedlab.workspace.sim;

import com.embedlab.workspace.boards.ArduinoBoard;
import com.embedlab.workspace.boards.FpgaBoard;
import com.embedlab.workspace.boards.FpgaBoardModel;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/** Module IV on the FPGA board: Exp 10 traffic FSM on the LEDs, Exp 12 FPGA counter read live by the ESP32. */
@Timeout(value = 180, unit = TimeUnit.SECONDS)
class FpgaBoardsTest {

    static final String EXP10_DYNAMIC = """
            library IEEE;
            use IEEE.STD_LOGIC_1164.ALL;
            entity Traffic_FSM is
                Port ( clk        : in  STD_LOGIC;
                       rst        : in  STD_LOGIC;
                       car_sensor : in  STD_LOGIC;
                       lights     : out STD_LOGIC_VECTOR(2 downto 0) ); -- R, Y, G
            end Traffic_FSM;
            architecture RTL of Traffic_FSM is
                type state_type is (S_RED, S_GREEN, S_YELLOW);
                signal current_state : state_type := S_RED;
            begin
                process(clk, rst)
                begin
                    if rst = '1' then
                        current_state <= S_RED;
                    elsif rising_edge(clk) then
                        case current_state is
                            when S_RED =>
                                if car_sensor = '1' then
                                    current_state <= S_GREEN;
                                end if;
                            when S_GREEN =>
                                current_state <= S_YELLOW;
                            when S_YELLOW =>
                                current_state <= S_RED;
                        end case;
                    end if;
                end process;
                lights <= "100" when current_state = S_RED else
                          "001" when current_state = S_GREEN else
                          "010";
            end RTL;
            """;

    static final String EXP12_STATIC = """
            library IEEE;
            use IEEE.STD_LOGIC_1164.ALL;
            use IEEE.NUMERIC_STD.ALL;
            entity Pulse_Counter is
                Port ( pulse_in : in  STD_LOGIC;
                       rst      : in  STD_LOGIC;
                       count_out: out STD_LOGIC_VECTOR(3 downto 0);
                       ovf_flag : out STD_LOGIC );
            end Pulse_Counter;
            architecture Behavioral of Pulse_Counter is
                signal cnt : unsigned(3 downto 0) := (others => '0');
            begin
                process(pulse_in, rst)
                begin
                    if rst = '1' then
                        cnt <= (others => '0');
                    elsif rising_edge(pulse_in) then
                        cnt <= cnt + 1;
                    end if;
                end process;
                count_out <= std_logic_vector(cnt);
                ovf_flag  <= '1' when cnt = "1111" else '0';
            end Behavioral;
            """;

    static final String EXP12_DYNAMIC = """
            const int BUS_PINS[4] = {16, 17, 18, 19};
            const int OVF_PIN = 23;
            void setup() {
              Serial.begin(115200);
              for (int i = 0; i < 4; i++) pinMode(BUS_PINS[i], INPUT);
              pinMode(OVF_PIN, INPUT);
            }
            void loop() {
              uint8_t fpgaCount = 0;
              for (int i = 0; i < 4; i++) {
                fpgaCount |= (digitalRead(BUS_PINS[i]) << i);
              }
              bool overflow = digitalRead(OVF_PIN);
              Serial.printf("FPGA Hardware Count: %u | Overflow Flag: %d\\n", fpgaCount, overflow);
              delay(250);
            }
            """;

    private Bench b;

    @AfterEach void stop() { if (b != null) b.stop(); }

    private FpgaBoardModel fpga() { return (FpgaBoardModel) b.engine.model("F1"); }

    /** Which lamp is lit: R (LED2), Y (LED1) or G (LED0). */
    private String lamp() {
        FpgaBoardModel m = fpga();
        return (m.led(2) ? "R" : "") + (m.led(1) ? "Y" : "") + (m.led(0) ? "G" : "");
    }

    @Test void exp10TrafficLightOnTheBoardLeds() {
        b = new Bench().boardFiles("F1", FpgaBoard.TYPE, 0, 0, "decoder.vhd", "", "fsm.vhd", EXP10_DYNAMIC, "dynamic", "clock", "10 Hz")
                .part("G", "GROUND", 300, 300).net("GND", "F1.GND", "G.GND").start().runMs(250);
        assertTrue(b.reports.stream().noneMatch(SimEnvironment.Report::error), b.reports.toString());
        assertEquals("R", lamp(), "no car: red");
        b.engine.setProperty("F1", "sw1", "true");                    // car_sensor = SW1 (automatic map)
        List<String> seq = new ArrayList<>();
        for (int i = 0; i < 40; i++) {
            b.runMs(25);
            String l = lamp();
            if (seq.isEmpty() || !seq.get(seq.size() - 1).equals(l)) seq.add(l);
        }
        assertTrue(seq.size() >= 4, seq.toString());
        assertEquals(List.of("R", "G", "Y", "R"), seq.subList(0, 4), "R → G → Y → R at 10 Hz");
        b.engine.setProperty("F1", "sw0", "true");                    // rst = SW0
        b.runMs(1);
        assertEquals("R", lamp(), "reset forces red at once");
        b.runMs(500);
        assertEquals("R", lamp(), "held in reset");
    }

    private Bench exp12(int pulses) {
        Bench x = new Bench()
                .boardFiles("F1", FpgaBoard.TYPE, 0, 0, "counter.vhd", EXP12_STATIC, null, null, "static", "pins", "pulse_in=IO8")
                .board("U1", ArduinoBoard.TYPE_ESP32, 600, 0, null, EXP12_DYNAMIC, "dynamic")
                .part("P1", "PULSE_GEN", -300, 200, "frequency", "200", "count", String.valueOf(pulses))
                .part("G", "GROUND", 300, 400)
                .net("PULSE", "P1.OUT", "F1.IO8")
                .net("GND", "F1.GND", "U1.GND", "P1.GND", "G.GND");
        int[] gpio = {16, 17, 18, 19, 23};
        for (int i = 0; i < 5; i++) x.net("B" + i, "F1.IO" + i, "U1.GPIO" + gpio[i]);
        return x;
    }

    private String lastLine() {
        List<String> l = b.lines("U1");
        return l.isEmpty() ? "" : l.get(l.size() - 1);
    }

    @Test void exp12McuReadsTheFpgaCount() throws Exception {
        b = exp12(5);
        b.p.title = "Exp 12 - FPGA-to-MCU bridge";
        com.embedlab.workspace.io.PracticalIO.save(b.p, java.nio.file.Path.of("target", "test-practicals", "exp12-fpga.embl"), null);
        b.start().runMs(600);
        assertTrue(b.reports.stream().noneMatch(SimEnvironment.Report::error), b.reports.toString());
        assertEquals("0101", fpga().sim().text("count_out"));
        assertEquals("FPGA Hardware Count: 5 | Overflow Flag: 0", lastLine());
    }

    @Test void exp12OverflowAt15AndWrap() {
        b = exp12(15).start().runMs(600);
        assertEquals("FPGA Hardware Count: 15 | Overflow Flag: 1", lastLine());
        b.stop();
        b = exp12(16).start().runMs(600);
        assertEquals("FPGA Hardware Count: 0 | Overflow Flag: 0", lastLine(), "16th pulse wraps 15 → 0");
    }

    @Test void vhdlErrorsReachTheProblemsList() {
        b = new Bench().boardFiles("F1", FpgaBoard.TYPE, 0, 0, "bad.vhd", EXP12_STATIC.replace("end process;", "end;"), null, null, "static")
                .part("G", "GROUND", 300, 300).net("GND", "F1.GND", "G.GND").start();
        var r = b.reports.stream().filter(SimEnvironment.Report::error).findFirst().orElseThrow();
        assertEquals("bad.vhd", r.file());
        assertTrue(r.line() > 1, r.toString());
    }
}
