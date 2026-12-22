package com.embedlab.workspace.boards;

import com.embedlab.circuit.api.ComponentModel;
import com.embedlab.clang.Program;
import com.embedlab.clang.interp.ProgramRunner;
import com.embedlab.mcu.McuCore;

/** A running programmable board, as the Code tab, debugger, memory view and instruments see it. */
public interface ProgrammableModel extends ComponentModel {
    String id();
    /** The source file the board runs now (its Static or Dynamic program). */
    String programFile();
    /** "Static" or "Dynamic". */
    String activeProgramLabel();
    Program program();
    ProgramRunner runner();
    McuCore mcu();
    String buildError();
    String statusText();
    /** Theme token for the status text: "ok", "warn-strong" or "error". */
    String statusToken();
    /** Baud rate of a serial port (0 if not started). */
    double uartBaud(int port);
    /** Timing assumptions shown with measurements. */
    String timingNote();
}
