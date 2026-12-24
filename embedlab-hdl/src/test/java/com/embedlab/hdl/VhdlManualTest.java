package com.embedlab.hdl;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** The 25CS211 VHDL designs (Exp 10 static/dynamic, Exp 12 static) simulate as the manual states. */
class VhdlManualTest {

    static final String EXP10_STATIC = """
            library IEEE;
            use IEEE.STD_LOGIC_1164.ALL;
            entity Traffic_Decoder is
                Port ( state_code : in  STD_LOGIC_VECTOR(1 downto 0);
                       lights     : out STD_LOGIC_VECTOR(2 downto 0) ); -- R, Y, G
            end Traffic_Decoder;
            architecture Behavioral of Traffic_Decoder is
            begin
                with state_code select
                    lights <= "100" when "00", -- Red
                              "010" when "01", -- Yellow
                              "001" when "10", -- Green
                              "100" when others;
            end Behavioral;
            """;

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

    private static void clock(VhdlSim s, String clk) {
        s.driveBit(clk, true);
        s.driveBit(clk, false);
    }

    @Test void exp10DecoderIsCombinational() {
        VhdlSim s = VhdlSim.elaborate(EXP10_STATIC);
        assertEquals("traffic_decoder", s.entity());
        String[][] table = {{"00", "100"}, {"01", "010"}, {"10", "001"}, {"11", "100"}};
        for (String[] row : table) {
            s.drive("state_code", new Value.Vec(new VType.Vec(VType.VecKind.SLV, 1, 0, true), new byte[]{Logic.of(row[0].charAt(0)), Logic.of(row[0].charAt(1))}));
            assertEquals(row[1], s.text("lights"), "state_code " + row[0]);
        }
    }

    @Test void exp10FsmRedGreenYellowRedWithReset() {
        VhdlSim s = VhdlSim.elaborate(EXP10_DYNAMIC);
        s.driveBit("clk", false);
        s.driveBit("rst", true);
        s.driveBit("car_sensor", false);
        assertEquals("100", s.text("lights"), "reset → S_RED");
        s.driveBit("rst", false);
        clock(s, "clk");
        assertEquals("100", s.text("lights"), "no car: stays red");
        s.driveBit("car_sensor", true);
        List<String> seq = new ArrayList<>();
        for (int i = 0; i < 4; i++) { clock(s, "clk"); seq.add(s.text("lights")); }
        assertEquals(List.of("001", "010", "100", "001"), seq, "Green → Yellow → Red → Green on rising edges");
        s.driveBit("rst", true);
        assertEquals("100", s.text("lights"), "asynchronous reset: red at once, without a clock edge");
        assertEquals("s_red", s.text("current_state"));
        s.driveBit("clk", true);
        assertEquals("100", s.text("lights"), "held in reset");
    }

    @Test void exp12CounterWrapsAndFlagsOverflowAt15() {
        VhdlSim s = VhdlSim.elaborate(EXP12_STATIC);
        s.driveBit("pulse_in", false);
        s.driveBit("rst", false);
        assertEquals("0000", s.text("count_out"));
        for (int i = 1; i <= 15; i++) {
            clock(s, "pulse_in");
            assertEquals(String.format("%4s", Integer.toBinaryString(i)).replace(' ', '0'), s.text("count_out"));
            assertEquals(i == 15 ? "1" : "0", s.text("ovf_flag"), "ovf at count " + i);
        }
        clock(s, "pulse_in");
        assertEquals("0000", s.text("count_out"), "15 → 0 wrap");
        assertEquals("0", s.text("ovf_flag"));
        clock(s, "pulse_in");
        s.driveBit("rst", true);
        assertEquals("0000", s.text("count_out"));
    }

    @Test void waveformAndVcd() {
        VhdlSim s = VhdlSim.elaborate(EXP12_STATIC);
        Waveform w = Waveform.attach(s);
        s.driveBit("rst", false);
        s.driveBit("pulse_in", false);              // 'U' → '1' would not be a rising edge (rising_edge needs '0' before)
        for (int t = 1; t <= 6; t++) { s.setTime(t * 10L); s.driveBit("pulse_in", t % 2 == 1); }
        assertEquals("0011", w.traces().get("count_out").valueAt(55));
        String vcd = w.toVcd("pulse_counter");
        assertTrue(vcd.contains("$var wire 4 ") && vcd.contains("count_out [3:0]"), vcd);
        assertTrue(vcd.contains("b0011"), vcd);
        assertTrue(vcd.contains("$timescale 1ns $end"));
    }

    @Test void teachingErrors() {
        String readOut = EXP12_STATIC.replace("count_out <= std_logic_vector(cnt);", "count_out <= std_logic_vector(cnt);\n    ovf_flag <= count_out(3);")
                .replace("    ovf_flag  <= '1' when cnt = \"1111\" else '0';\n", "");
        VhdlException e = assertThrows(VhdlException.class, () -> VhdlSim.elaborate(readOut));
        assertTrue(e.getMessage().contains("Output port 'count_out' cannot be read"), e.toString());

        String twoDrivers = EXP12_STATIC.replace("    ovf_flag  <= '1' when cnt = \"1111\" else '0';", "    ovf_flag <= '1';\n    ovf_flag <= '0';");
        e = assertThrows(VhdlException.class, () -> VhdlSim.elaborate(twoDrivers));
        assertTrue(e.getMessage().contains("driven by two processes"), e.toString());

        String width = EXP12_STATIC.replace("cnt <= (others => '0');", "cnt <= \"000\";");
        VhdlSim s = VhdlSim.elaborate(width);
        e = assertThrows(VhdlException.class, () -> s.driveBit("rst", true));
        assertTrue(e.getMessage().contains("Width mismatch"), e.toString());
        assertEquals(16, e.line, "the line of cnt <= \"000\"");

        String slv = EXP12_STATIC.replace("count_out <= std_logic_vector(cnt);", "count_out <= cnt;");
        e = assertThrows(VhdlException.class, () -> VhdlSim.elaborate(slv));
        assertTrue(e.getMessage().contains("Type mismatch") && e.hint.contains("std_logic_vector("), e.toString());

        e = assertThrows(VhdlException.class, () -> VhdlSim.elaborate(EXP10_DYNAMIC.replace("end case;", "end if;")));
        assertTrue(e.line > 0);
        e = assertThrows(VhdlException.class, () -> VhdlSim.elaborate(EXP12_STATIC.replace("use IEEE.NUMERIC_STD.ALL;", "use IEEE.STD_LOGIC_UNSIGNED.ALL;")));
        assertTrue(e.hint.contains("NUMERIC_STD"));
    }

    @Test void combinationalLoopIsReported() {
        String src = """
                library IEEE; use IEEE.STD_LOGIC_1164.ALL;
                entity osc is port ( en : in std_logic; q : buffer std_logic := '0' ); end osc;
                architecture a of osc is begin
                  q <= not q when en = '1' else q;
                end a;
                """;
        VhdlSim s = VhdlSim.elaborate(src);
        VhdlException e = assertThrows(VhdlException.class, () -> s.driveBit("en", true));
        assertTrue(e.getMessage().contains("does not settle"));
    }
}
