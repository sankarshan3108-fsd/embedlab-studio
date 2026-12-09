package com.embedlab.clang;

import com.embedlab.clang.ast.Ast;
import com.embedlab.clang.ast.CType;
import com.embedlab.clang.interp.ProgramRunner;
import com.embedlab.vmcu.Vmcu;
import com.embedlab.vmcu.VmcuRegisters;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

@org.junit.jupiter.api.Timeout(value = 20, unit = java.util.concurrent.TimeUnit.SECONDS)
class InterpreterTest {

    private final List<ProgramRunner> runners = new ArrayList<>();

    @AfterEach void cleanup() { runners.forEach(ProgramRunner::kill); }

    static Program compile(String src) throws CompileException {
        return Compiler.compile("main.c", n -> n.equals("main.c") ? src : null, Compiler.Options.DEFAULT);
    }

    private ProgramRunner start(String src) throws CompileException {
        ProgramRunner r = new ProgramRunner(compile(src), new Vmcu("U1", 16_000_000, 3.3, null));
        runners.add(r);
        return r;
    }

    private static long global(ProgramRunner r, String name) {
        Ast.Var v = r.program().globals().stream().filter(x -> x.name.equals(name)).findFirst().orElseThrow();
        if (v.type instanceof CType.Int it) return it.normalize(r.mcu().read(v.address, it.bytes));
        return r.mcu().read(v.address, 4);
    }

    private static long element(ProgramRunner r, String name, int index) {
        Ast.Var v = r.program().globals().stream().filter(x -> x.name.equals(name)).findFirst().orElseThrow();
        CType.Arr a = (CType.Arr) v.type;
        CType.Int it = (CType.Int) a.elem;
        return it.normalize(r.mcu().read(v.address + (long) index * it.bytes, it.bytes));
    }

    private static ProgramRunner.Outcome runFor(ProgramRunner r, long cycles) {
        long end = r.mcu().cycles() + cycles;
        ProgramRunner.Outcome o = ProgramRunner.Outcome.LIMIT;
        while (r.mcu().cycles() < end) {
            o = r.runUntil(end);
            if (o == ProgramRunner.Outcome.FAULT || o == ProgramRunner.Outcome.PAUSED || o == ProgramRunner.Outcome.STOPPED) break;
        }
        return o;
    }

    private static long reg(ProgramRunner r, String name) { return r.mcu().read(VmcuRegisters.byName(name).address(), 4); }

    // ------------------------------------------------------------------ integer semantics

    @Test void integerPromotionWrapShiftsAndPrecedence() throws Exception {
        ProgramRunner r = start("""
                #include <stdint.h>
                uint8_t a = 200, b = 100;
                int sum; uint8_t sum8; int neg; int rem; unsigned int u; int prec; int sh; uint32_t big; int cmp;
                int8_t s8; uint16_t u16; int32_t m; uint32_t ush; int32_t ash; char c;
                int main(void) {
                    sum = a + b;            /* promoted to int: 300 */
                    sum8 = a + b;           /* wraps in uint8_t: 44 */
                    neg = -7 / 2;           /* truncates toward zero: -3 */
                    rem = -7 % 2;           /* sign of dividend: -1 */
                    u = 0u - 1;             /* unsigned wrap: 4294967295 */
                    prec = 2 + 3 * 4 << 1;  /* (2 + 12) << 1 = 28 */
                    sh = 1 << 4 | 1;        /* 17 */
                    big = 0xFFFFFFFFu + 2;  /* 1 */
                    cmp = (-1 < 0u);        /* -1 becomes 0xFFFFFFFF: false */
                    s8 = 127; s8++;         /* -128 */
                    u16 = 65535; u16 += 1;  /* 0 */
                    m = 46341 * 46341;      /* overflows int: wraps to -2147479015 */
                    ush = 0x80000000u >> 31;/* logical shift: 1 */
                    ash = (int32_t)0x80000000 >> 31; /* arithmetic shift: -1 */
                    c = 'A' + 2;            /* 'C' */
                    return 0;
                }
                """);
        runFor(r, 50_000);
        assertNull(r.fault(), () -> r.fault().toString());
        assertEquals(300, global(r, "sum"));
        assertEquals(44, global(r, "sum8"));
        assertEquals(-3, global(r, "neg"));
        assertEquals(-1, global(r, "rem"));
        assertEquals(4294967295L, global(r, "u") & 0xFFFFFFFFL);
        assertEquals(28, global(r, "prec"));
        assertEquals(17, global(r, "sh"));
        assertEquals(1, global(r, "big"));
        assertEquals(0, global(r, "cmp"));
        assertEquals(-128, global(r, "s8"));
        assertEquals(0, global(r, "u16"));
        assertEquals(-2147479015L, global(r, "m"));
        assertEquals(1, global(r, "ush"));
        assertEquals(-1, global(r, "ash"));
        assertEquals('C', global(r, "c"));
    }

    @Test void pointersArraysStructsAndRecursion() throws Exception {
        ProgramRunner r = start("""
                int arr[5] = {1, 2, 3, 4, 5};
                int total, second, ysum, f5, len;
                int *p;
                struct Pt { int x; int y; };
                struct Pt pts[2];
                char msg[] = "hello";
                void bump(int *q) { (*q)++; }
                int fact(int n) { return n <= 1 ? 1 : n * fact(n - 1); }
                int main(void) {
                    for (int i = 0; i < 5; i++) total += arr[i];
                    p = arr;
                    p++;
                    second = *p;
                    bump(&arr[0]);
                    pts[0].x = 1;
                    pts[1].y = 7;
                    struct Pt *pp = &pts[1];
                    ysum = pp->y + pts[0].x;
                    f5 = fact(5);
                    while (msg[len] != 0) len++;
                    switch (len) { case 4: total = -1; break; case 5: total += 100; break; default: total = -2; }
                    return 0;
                }
                """);
        runFor(r, 100_000);
        assertNull(r.fault(), () -> r.fault().toString());
        assertEquals(115, global(r, "total"));
        assertEquals(2, global(r, "second"));
        assertEquals(2, element(r, "arr", 0));
        assertEquals(8, global(r, "ysum"));
        assertEquals(120, global(r, "f5"));
        assertEquals(5, global(r, "len"));
    }

    @Test void floats() throws Exception {
        ProgramRunner r = start("""
                float f; double d; int i; float avg;
                int main(void) {
                    f = 1.5f * 3;        /* 4.5 */
                    d = 10.0 / 4;        /* 2.5 */
                    i = (int)(7.9);      /* 7 */
                    int s = 7; avg = s / 2;   /* integer division first: 3.0 */
                    return 0;
                }
                """);
        runFor(r, 20_000);
        Ast.Var fv = r.program().globals().stream().filter(x -> x.name.equals("f")).findFirst().orElseThrow();
        assertEquals(4.5f, Float.intBitsToFloat((int) r.mcu().read(fv.address, 4)));
        Ast.Var dv = r.program().globals().stream().filter(x -> x.name.equals("d")).findFirst().orElseThrow();
        assertEquals(2.5, Double.longBitsToDouble(r.mcu().read(dv.address, 8)));
        assertEquals(7, global(r, "i"));
        Ast.Var av = r.program().globals().stream().filter(x -> x.name.equals("avg")).findFirst().orElseThrow();
        assertEquals(3.0f, Float.intBitsToFloat((int) r.mcu().read(av.address, 4)));
    }

    // ------------------------------------------------------------------ registers, timing and interrupts

    @Test void registerBlinkTiming() throws Exception {
        ProgramRunner r = start("""
                #include "vmcu.h"
                int main(void) {
                    GPIOA_DIR |= (1u << 5);
                    while (1) {
                        GPIOA_OUT ^= (1u << 5);
                        delay(500);
                    }
                }
                """);
        long ms = 16_000;
        runFor(r, 250 * ms);
        assertEquals(1 << 5, reg(r, "GPIOA_OUT"), "on during the first 500 ms");
        runFor(r, 500 * ms);
        assertEquals(0, reg(r, "GPIOA_OUT"), "off during 500..1000 ms");
        runFor(r, 500 * ms);
        assertEquals(1 << 5, reg(r, "GPIOA_OUT"));
    }

    @Test void timerInterruptCountsMilliseconds() throws Exception {
        ProgramRunner r = start("""
                #include "vmcu.h"
                volatile uint32_t ticks;
                ISR(TIM0_vect) {
                    TIM0_SR = TIM_SR_UIF;   /* clear the flag (write 1 to clear) */
                    ticks++;
                }
                int main(void) {
                    TIM0_PSC = 15;          /* 16 MHz / 16 = 1 MHz */
                    TIM0_ARR = 999;         /* 1000 ticks = 1 ms */
                    TIM0_CTRL = TIM_CTRL_CEN | TIM_CTRL_UIE;
                    NVIC_EN = (1u << TIM0_IRQn);
                    while (1) { }
                }
                """);
        runFor(r, 16_000 * 10 + 8_000);
        assertEquals(10, global(r, "ticks"));
        assertTrue(r.mcu().interruptCount() >= 10);
        assertTrue(r.program().warnings().stream().noneMatch(w -> w.message().contains("not volatile")));
    }

    @Test void attachInterruptOnButton() throws Exception {
        ProgramRunner r = start("""
                #include <Arduino.h>
                volatile int presses = 0;
                void onPress(void) { presses++; }
                void setup() {
                    pinMode(PC13, INPUT_PULLUP);
                    attachInterrupt(digitalPinToInterrupt(PC13), onPress, FALLING);
                }
                void loop() { }
                """);
        runFor(r, 10_000);
        int pc13 = 32 + 13;
        r.mcu().sampleInput(pc13, 3.3, false);
        runFor(r, 1_000);
        assertEquals(0, global(r, "presses"));
        r.mcu().sampleInput(pc13, 0.0, false);   // falling edge
        runFor(r, 1_000);
        assertEquals(1, global(r, "presses"));
        r.mcu().sampleInput(pc13, 3.3, false);   // rising: ignored
        runFor(r, 1_000);
        r.mcu().sampleInput(pc13, 0.0, false);
        runFor(r, 1_000);
        assertEquals(2, global(r, "presses"));
        assertEquals(0, reg(r, "EXTI_PR"), "the library ISR clears the pending bit");
    }

    @Test void halPinModeAndPwm() throws Exception {
        ProgramRunner r = start("""
                #include <Arduino.h>
                void setup() { pinMode(LED_BUILTIN, OUTPUT); digitalWrite(LED_BUILTIN, HIGH); analogWrite(PA6, 64); }
                void loop() { }
                """);
        runFor(r, 20_000);
        assertEquals(1 << 5, reg(r, "GPIOA_OUT"));
        assertEquals(1 << 5 | 1 << 6, reg(r, "GPIOA_DIR"));
        assertEquals(255, reg(r, "TIM0_ARR"));
        assertEquals(64, reg(r, "TIM0_CCR1"));
        assertEquals(0x9, reg(r, "TIM0_CTRL"));
        // the register writes behind digitalWrite are recorded for "Show what this HAL call does"
        var traces = r.interpreter().halTraces().get("main.c:2");
        assertTrue(traces.get("digitalWrite").stream().anyMatch(s -> s.startsWith("GPIOA_SET")), traces.toString());
        assertTrue(traces.get("pinMode").stream().anyMatch(s -> s.startsWith("GPIOA_DIR")), traces.toString());
    }

    @Test void printfAndSerialOutput() throws Exception {
        ProgramRunner r = start("""
                #include <Arduino.h>
                #include <stdio.h>
                void setup() {
                    Serial.begin(9600);
                    printf("x=%d hex=%04X f=%.2f s=%s\\n", 42, 255, 3.14159, "ok");
                    Serial.print(10); Serial.print(' '); Serial.print(255, HEX); Serial.print(' '); Serial.println(2.5);
                }
                void loop() { }
                """);
        StringBuilder out = new StringBuilder();
        r.mcu().setUartListener((port, v, c) -> { if (port == 0) out.append((char) v); });
        runFor(r, 1_500_000);   // ~39 characters × 10 bits at 9600 baud ≈ 41 ms
        assertEquals("x=42 hex=00FF f=3.14 s=ok\n10 FF 2.50\r\n", out.toString());
    }

    @Test void analogReadAndSerialTiming() throws Exception {
        ProgramRunner r = start("""
                #include <Arduino.h>
                int raw, raw10;
                unsigned long t0, t1;
                void setup() {
                    Serial.begin(9600);
                    raw = analogRead(A0);
                    analogReadResolution(10);
                    raw10 = analogRead(A0);
                    t0 = micros();
                    Serial.print("0123456789012345678901234");   /* 25 chars: FIFO holds 16, so it waits */
                    t1 = micros();
                    analogWrite(PA4, 128);
                }
                void loop() { }
                """);
        r.mcu().sampleInput(0, 2.475, false);                 // PA0 = 3/4 of 3.3 V
        runFor(r, 400_000);
        assertNull(r.fault(), () -> r.fault().toString());
        assertEquals(3072, global(r, "raw"));                 // floor(2.475 / 3.3 × 4096)
        assertEquals(768, global(r, "raw10"));
        long waitedUs = global(r, "t1") - global(r, "t0");
        // 25 − 16 = 9 bytes must leave the FIFO first: ≈ 9 frames × 1.04 ms
        assertTrue(waitedUs > 8_000 && waitedUs < 11_000, "blocking time " + waitedUs + " µs");
        assertEquals(512, reg(r, "DAC_DATA"));
    }

    // ------------------------------------------------------------------ debugger

    @Test void breakpointsAndStepping() throws Exception {
        ProgramRunner r = start("""
                int a, b;
                int twice(int x) {
                    return 2 * x;
                }
                int main(void) {
                    a = 1;
                    b = twice(a);
                    a = 5;
                    while (1) { }
                }
                """);
        r.setBreakpoints(Set.of("main.c:7"));
        assertEquals(ProgramRunner.Outcome.PAUSED, runFor(r, 100_000));
        assertEquals(7, r.pausedLine());
        assertEquals(1, global(r, "a"));
        assertEquals(0, global(r, "b"));
        r.stepInto();
        runFor(r, 100_000);
        assertEquals(3, r.pausedLine(), "step into enters twice()");
        assertEquals("twice", r.callStack().get(0).function.name);
        r.stepOut();
        runFor(r, 100_000);
        assertEquals(8, r.pausedLine(), "step out returns to main");
        assertEquals(2, global(r, "b"));
        r.resume();
        runFor(r, 100_000);
        assertEquals(5, global(r, "a"));
    }

    // ------------------------------------------------------------------ diagnostics

    @Test void compileErrorsHaveLinesAndHints() {
        CompileException e = assertThrows(CompileException.class, () -> compile("int main(void) {\n  int x = 1\n  return x;\n}\n"));
        Diagnostic d = e.diagnostics().get(0);
        assertEquals(2, d.line());
        assertTrue(d.message().contains("Missing ';'"), d.toString());

        e = assertThrows(CompileException.class, () -> compile("#include <Arduino.h>\nvoid setup(){ pinMode(13, OUTPUT); digitalwrite(13, HIGH); }\nvoid loop(){}\n"));
        assertTrue(e.diagnostics().get(0).hint().contains("digitalWrite"), e.diagnostics().get(0).toString());

        e = assertThrows(CompileException.class, () -> compile("int main(void) { int *p = malloc(10); return 0; }"));
        assertTrue(e.diagnostics().get(0).message().contains("malloc"));
        assertTrue(e.diagnostics().get(0).hint().contains("array"));

        e = assertThrows(CompileException.class, () -> compile("#include <avr/io.h>\nint main(void){return 0;}"));
        assertTrue(e.diagnostics().get(0).message().contains("not available"));

        e = assertThrows(CompileException.class, () -> compile("int main(void) { y = 3; return 0; }"));
        assertTrue(e.diagnostics().get(0).message().contains("'y' was not declared"));

        e = assertThrows(CompileException.class, () -> compile("void f(void) {}"));
        assertTrue(e.diagnostics().get(0).message().contains("No main()"));

        e = assertThrows(CompileException.class, () -> compile("#include <stdint.h>\nISR(TIMER0_vect) { }\nint main(void){return 0;}"));
        assertTrue(e.diagnostics().get(0).message().contains("Unknown interrupt vector"));
    }

    @Test void volatileWarningForIsrSharedVariable() throws Exception {
        Program p = compile("""
                #include <Arduino.h>
                int count;
                void onPress(void) { count++; }
                void setup() { attachInterrupt(digitalPinToInterrupt(PC13), onPress, FALLING); }
                void loop() { if (count > 3) digitalWrite(LED_BUILTIN, HIGH); }
                """);
        assertTrue(p.warnings().stream().anyMatch(w -> w.message().contains("'count' is shared") && w.line() == 2), p.warnings().toString());
    }

    @Test void runtimeFaults() throws Exception {
        ProgramRunner r = start("int z; int q; int a[3];\nint main(void) {\n  q = 10 / z;\n  return 0;\n}\n");
        assertEquals(ProgramRunner.Outcome.FAULT, runFor(r, 10_000));
        assertEquals(3, r.fault().line);
        assertTrue(r.fault().getMessage().contains("Division by zero"));

        ProgramRunner r2 = start("int a[3];\nint main(void) {\n  for (int i = 0; i <= 3; i++) a[i] = i;\n  return 0;\n}\n");
        assertEquals(ProgramRunner.Outcome.FAULT, runFor(r2, 100_000));
        assertTrue(r2.fault().getMessage().contains("outside a[0..2]"), r2.fault().toString());
    }

    @Test void macrosAndConditionals() throws Exception {
        ProgramRunner r = start("""
                #define LED 5
                #define SQUARE(x) ((x) * (x))
                #define DEBUG
                int v, w;
                int main(void) {
                #ifdef DEBUG
                    v = SQUARE(LED + 1);
                #else
                    v = -1;
                #endif
                #if defined(DEBUG) && LED > 3
                    w = 1;
                #endif
                    return 0;
                }
                """);
        runFor(r, 10_000);
        assertEquals(36, global(r, "v"));
        assertEquals(1, global(r, "w"));
    }
}
