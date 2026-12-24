package com.embedlab.app.ui.code;

import com.embedlab.app.ui.views.GuideActions;
import com.embedlab.circuit.registry.ComponentRegistry;
import com.embedlab.content.labmanual.Experiment;
import com.embedlab.content.labmanual.LabManual;
import com.embedlab.isa.arm.ArmAssembler;
import com.embedlab.workspace.model.Practical;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Export for real tools: Wokwi for ESP32 practicals, .s for ARM, .vhd + testbench + VCD for FPGA designs. */
class RealToolExportTest {

    private static Practical withCode(String id) {
        Experiment e = LabManual.get().experiment(id).orElseThrow();
        Practical p = GuideActions.blankFor(e);
        for (Experiment.Code c : new Experiment.Code[]{e.staticCode, e.dynamicCode}) {
            String board = c.board == null || c.board.isBlank() ? e.boards.get(0) : c.board;
            com.embedlab.app.ui.views.GuideActionsAccess.put(p, board, c == e.staticCode ? "static" : "dynamic", c.fileName, c.text, c.language);
        }
        return p;
    }

    @Test void everyKindOfBoardExports() throws Exception {
        ComponentRegistry reg = ComponentRegistry.loadDefault();
        RealToolExport.Bundle esp = RealToolExport.bundle(withCode("exp02"), reg);
        assertTrue(esp.files().containsKey("wokwi/diagram.json") && esp.files().containsKey("wokwi/sketch.ino"), esp.files().keySet().toString());

        RealToolExport.Bundle arm = RealToolExport.bundle(withCode("exp09"), reg);
        String s = arm.files().keySet().stream().filter(f -> f.startsWith("arm/") && f.endsWith(".s")).findFirst().map(arm.files()::get).orElseThrow();
        assertTrue(s.contains("B     swi_handler") && s.contains("arm-none-eabi-as"), s);
        assertTrue(ArmAssembler.assemble("x.s", s, new ArmAssembler.Options(false)).ok(), "the exported .s assembles without the aid");
        assertTrue(arm.files().keySet().stream().anyMatch(f -> f.startsWith("arm/") && f.endsWith(".c")));
        RealToolExport.Bundle fpga = RealToolExport.bundle(withCode("exp12"), reg);
        assertTrue(fpga.files().containsKey("vhdl/pulse_counter.vhd"), fpga.files().keySet().toString());
        assertTrue(fpga.files().get("vhdl/tb_pulse_counter.vhd").contains("uut: entity work.pulse_counter"));
        assertTrue(fpga.files().get("vhdl/pulse_counter.vcd").contains("count_out [3:0]"));
        assertTrue(fpga.files().containsKey("wokwi/diagram.json"), "the ESP32 host of Exp 12 also goes to Wokwi");
    }
}
