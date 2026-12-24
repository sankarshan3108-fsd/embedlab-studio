package com.embedlab.clang.hal;

import com.embedlab.clang.rt.Builtins;
import com.embedlab.clang.rt.Runtime;
import com.embedlab.mcu.lpc.Lpc2148Mcu;

/**
 * Library of the LPC2148 (register-level C): the C library with printf/puts/putchar writing to UART0 (the Serial
 * Monitor), nothing else — GPIO, external interrupts and the VIC are programmed through the lpc214x.h registers.
 */
public final class Lpc2148Hal {
    private Lpc2148Hal() {}

    public static Builtins create() {
        Builtins b = new Builtins();
        CommonLib.install(b, Lpc2148Hal::uart0);
        String arduino = "This is an Arduino function. On the LPC2148 program the registers directly (IODIR0, IOSET0, IOCLR0, IOPIN0 …) — "
                + "see lpc214x.h.";
        for (String n : new String[]{"pinMode", "digitalWrite", "digitalRead", "analogRead", "analogWrite", "delay", "millis", "micros", "attachInterrupt"})
            b.unsupported(n, arduino);
        return b;
    }

    /** printf output: one character per U0THR write (115200 baud 8N1 to the Serial Monitor). */
    static void uart0(Runtime rt, String text) {
        Lpc2148Mcu m = (Lpc2148Mcu) rt.mcu();
        for (char c : text.toCharArray()) m.uartTransmit(c & 0xFF);
        rt.work(text.length() * 40L);
    }
}
