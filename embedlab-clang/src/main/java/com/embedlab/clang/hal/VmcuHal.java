package com.embedlab.clang.hal;

import com.embedlab.clang.ast.Ast;
import com.embedlab.clang.ast.CType;
import com.embedlab.clang.interp.Interpreter;
import com.embedlab.clang.interp.RuntimeFault;
import com.embedlab.clang.rt.Builtin;
import com.embedlab.clang.rt.Builtins;
import com.embedlab.clang.rt.Runtime;
import com.embedlab.clang.rt.Val;
import com.embedlab.vmcu.Irq;
import com.embedlab.vmcu.Vmcu;
import com.embedlab.vmcu.VmcuRegisters;

import java.util.List;
import java.util.Random;

import static com.embedlab.clang.ast.CType.*;

/**
 * The HAL / Arduino-style API, implemented ON TOP of the VMCU register layer: every call performs ordinary register
 * reads and writes (visible in "Show what this HAL call does").
 */
public final class VmcuHal {
    private VmcuHal() {}

    public static final int INPUT = 0, OUTPUT = 1, INPUT_PULLUP = 2, INPUT_PULLDOWN = 3;
    public static final int RISING = 1, FALLING = 2, CHANGE = 3;

    /** Per-run HAL state. */
    public static final class State {
        final Ast.Function[] handlers = new Ast.Function[16];
        Random random = new Random(1);
        int adcBits = 12;
        boolean dispatcherInstalled;
    }

    private static long reg(String name) { return VmcuRegisters.byName(name).address(); }

    private static String port(int pin) { return "GPIO" + (char) ('A' + pin / 16); }

    private static int checkPin(Runtime rt, long pin, String fn) {
        if (pin < 0 || pin >= Vmcu.PINS)
            throw new RuntimeFault(null, 0, fn + "(): pin " + pin + " does not exist.", "Use PA0..PA15, PB0..PB15 or PC0..PC15 (0–47).");
        return (int) pin;
    }

    private static void rmw(Runtime rt, long addr, long clear, long set) {
        long v = rt.load(addr, 4);
        rt.store(addr, 4, (v & ~clear) | set);
    }

    /** Builtins available to every VMCU program. */
    public static Builtins create() {
        Builtins b = new Builtins();
        gpio(b);
        timing(b);
        interrupts(b);
        pwm(b);
        analog(b);
        mathAndUtil(b);
        text(b);
        BusHal.install(b);
        DeviceHal.install(b);
        unsupported(b);
        return b;
    }

    // ------------------------------------------------------------------ GPIO

    private static void gpio(Builtins b) {
        b.fn("pinMode", VOID, List.of(INT, INT), 20,
                "Sets GPIOx_DIR (1 = output) and GPIOx_PUPD (01 pull-up, 10 pull-down) for the pin.", (rt, a) -> {
                    int pin = checkPin(rt, a[0].i, "pinMode");
                    int bit = pin % 16;
                    String p = port(pin);
                    int mode = (int) a[1].i;
                    if (mode == OUTPUT) {
                        rmw(rt, reg(p + "_DIR"), 0, 1L << bit);
                    } else {
                        rmw(rt, reg(p + "_DIR"), 1L << bit, 0);
                        long pull = mode == INPUT_PULLUP ? 1 : mode == INPUT_PULLDOWN ? 2 : 0;
                        rmw(rt, reg(p + "_PUPD"), 3L << (2 * bit), pull << (2 * bit));
                    }
                    return Val.VOID;
                });
        b.fn("digitalWrite", VOID, List.of(INT, INT), 12,
                "Writes 1 << bit to GPIOx_SET (HIGH) or GPIOx_CLR (LOW): an atomic change of GPIOx_OUT.", (rt, a) -> {
                    int pin = checkPin(rt, a[0].i, "digitalWrite");
                    int bit = pin % 16;
                    String p = port(pin);
                    if ((rt.load(reg(p + "_DIR"), 4) >> bit & 1) == 0)
                        rt.warn("digitalWrite(" + Vmcu.pinName(pin) + ") on a pin configured as INPUT has no effect. Call pinMode("
                                + Vmcu.pinName(pin) + ", OUTPUT) first.");
                    rt.store(reg(p + (a[1].i != 0 ? "_SET" : "_CLR")), 4, 1L << bit);
                    return Val.VOID;
                });
        b.fn("digitalRead", INT, List.of(INT), 10, "Returns (GPIOx_IN >> bit) & 1.", (rt, a) -> {
            int pin = checkPin(rt, a[0].i, "digitalRead");
            return Val.ofInt(rt.load(reg(port(pin) + "_IN"), 4) >> (pin % 16) & 1);
        });
    }

    // ------------------------------------------------------------------ timing

    private static void timing(Builtins b) {
        b.fn("delay", VOID, List.of(ULONG), 4, "Busy-waits the given number of milliseconds (interrupts still run).", (rt, a) -> {
            rt.idle(a[0].i * rt.mcu().clockHz() / 1000);
            return Val.VOID;
        });
        b.fn("delayMicroseconds", VOID, List.of(UINT), 4, "Busy-waits the given number of microseconds.", (rt, a) -> {
            rt.idle(a[0].i * rt.mcu().clockHz() / 1_000_000);
            return Val.VOID;
        });
        b.fn("millis", ULONG, List.of(), 6, "Milliseconds since reset, from the SYS_CYCLES cycle counter (wraps after ~49.7 days).",
                (rt, a) -> Val.ofInt(ULONG, ULONG.normalize(rt.mcu().cycles() * 1000 / rt.mcu().clockHz())));
        b.fn("micros", ULONG, List.of(), 6, "Microseconds since reset, from the cycle counter (wraps after ~71.6 minutes).",
                (rt, a) -> Val.ofInt(ULONG, ULONG.normalize(rt.mcu().cycles() * 1_000_000 / rt.mcu().clockHz())));
    }

    // ------------------------------------------------------------------ interrupts

    private static void interrupts(Builtins b) {
        b.fn("digitalPinToInterrupt", INT, List.of(INT), 1, "On the VMCU every pin can interrupt: returns the pin number.",
                (rt, a) -> Val.ofInt(a[0].i));
        b.fn("attachInterrupt", VOID, List.of(INT, Builtin.FUNCTION, INT), 40,
                "Configures EXTI_PORTSEL, EXTI_RTSR/FTSR and EXTI_IMR for the pin's line and enables the EXTI IRQ in NVIC_EN.",
                (rt, a) -> {
                    int pin = checkPin(rt, a[0].i, "attachInterrupt");
                    int line = pin % 16;
                    int mode = (int) a[2].i;
                    if (mode < RISING || mode > CHANGE)
                        throw new RuntimeFault(null, 0, "attachInterrupt(): mode must be RISING, FALLING or CHANGE.", "LOW/HIGH level interrupts are not supported.");
                    State st = rt.state(State.class);
                    st.handlers[line] = (Ast.Function) a[1].obj;
                    installDispatcher(rt, st);
                    rmw(rt, reg("EXTI_PORTSEL"), 3L << (2 * line), (long) (pin / 16) << (2 * line));
                    rmw(rt, reg("EXTI_RTSR"), 1L << line, (mode & RISING) != 0 ? 1L << line : 0);
                    rmw(rt, reg("EXTI_FTSR"), 1L << line, (mode & FALLING) != 0 ? 1L << line : 0);
                    rt.store(reg("EXTI_PR"), 4, 1L << line);
                    rmw(rt, reg("EXTI_IMR"), 0, 1L << line);
                    rmw(rt, reg("NVIC_EN"), 0, 1L << Irq.forExtiLine(line).number());
                    return Val.VOID;
                });
        b.fn("detachInterrupt", VOID, List.of(INT), 10, "Clears the pin's EXTI_IMR bit.", (rt, a) -> {
            int pin = checkPin(rt, a[0].i, "detachInterrupt");
            rmw(rt, reg("EXTI_IMR"), 1L << (pin % 16), 0);
            rt.state(State.class).handlers[pin % 16] = null;
            return Val.VOID;
        });
        Builtin.Impl on = (rt, a) -> { rt.store(reg("SYS_PRIMASK"), 4, 0); return Val.VOID; };
        Builtin.Impl off = (rt, a) -> { rt.store(reg("SYS_PRIMASK"), 4, 1); return Val.VOID; };
        for (String n : List.of("interrupts", "sei", "__enable_irq")) b.fn(n, VOID, List.of(), 1, "Clears SYS_PRIMASK: interrupts allowed.", on);
        for (String n : List.of("noInterrupts", "cli", "__disable_irq")) b.fn(n, VOID, List.of(), 1, "Sets SYS_PRIMASK: all interrupts held off.", off);
        b.fn("NVIC_EnableIRQ", VOID, List.of(INT), 4, "Sets bit n of NVIC_EN.", (rt, a) -> { rmw(rt, reg("NVIC_EN"), 0, 1L << a[0].i); return Val.VOID; });
        b.fn("NVIC_DisableIRQ", VOID, List.of(INT), 4, "Clears bit n of NVIC_EN.", (rt, a) -> { rmw(rt, reg("NVIC_EN"), 1L << a[0].i, 0); return Val.VOID; });
        b.fn("NVIC_SetPriority", VOID, List.of(INT, INT), 6, "Writes the IRQ's priority byte in NVIC_PRIn (0 = most urgent, 15 = least).",
                (rt, a) -> {
                    int irq = (int) a[0].i;
                    long addr = reg("NVIC_PRI0") + (irq / 4) * 4L;
                    int sh = (irq % 4) * 8;
                    rmw(rt, addr, 0xFFL << sh, (a[1].i & 0x0F) << sh);
                    return Val.VOID;
                });
    }

    private static void installDispatcher(Runtime rt, State st) {
        if (st.dispatcherInstalled || !(rt instanceof Interpreter in)) return;
        st.dispatcherInstalled = true;
        in.registerDispatcher((interp, irq) -> {
            int lines = switch (irq) {
                case EXTI0 -> 1;
                case EXTI1 -> 2;
                case EXTI2 -> 4;
                case EXTI3 -> 8;
                case EXTI4_15 -> 0xFFF0;
                default -> 0;
            };
            if (lines == 0) return false;
            long pr = interp.load(reg("EXTI_PR"), 4) & interp.load(reg("EXTI_IMR"), 4) & lines;
            boolean handled = false;
            for (int l = 0; l < 16; l++) {
                if ((pr >> l & 1) == 0) continue;
                interp.store(reg("EXTI_PR"), 4, 1L << l);   // library ISR clears the pending bit for you
                if (st.handlers[l] != null) { interp.call(st.handlers[l]); handled = true; }
            }
            return handled;
        });
    }

    // ------------------------------------------------------------------ PWM

    private static void pwm(Builtins b) {
        b.fn("analogWrite", VOID, List.of(INT, INT), 30,
                "PWM at ~1 kHz with 256 steps on PA6 (TIM0), PA7 (TIM1), PB0 (TIM2) or PB1 (TIM3): sets TIMn_PSC/ARR/CCR1 and CTRL = CEN | PWM1EN.",
                (rt, a) -> {
                    int pin = checkPin(rt, a[0].i, "analogWrite");
                    long duty = Math.max(0, Math.min(255, a[1].i));
                    if (pin == Vmcu.DAC_PIN) {             // PA4 has a real DAC: 0–255 → DAC_DATA 0–1020
                        rt.store(reg("DAC_DATA"), 4, duty * 4);
                        rt.store(reg("DAC_CTRL"), 4, 1);
                        return Val.VOID;
                    }
                    int tim = -1;
                    for (int t = 0; t < 4; t++) if (Vmcu.TIMER_PIN[t] == pin) tim = t;
                    if (tim < 0) {
                        rt.warn("analogWrite(" + Vmcu.pinName(pin) + "): this pin has no PWM timer. PWM pins are PA6, PA7, PB0 and PB1. "
                                + "Writing a digital " + (duty < 128 ? "LOW" : "HIGH") + " instead.");
                        rmw(rt, reg(port(pin) + "_DIR"), 0, 1L << (pin % 16));
                        rt.store(reg(port(pin) + (duty < 128 ? "_CLR" : "_SET")), 4, 1L << (pin % 16));
                        return Val.VOID;
                    }
                    String t = "TIM" + tim;
                    long psc = Math.max(0, rt.mcu().clockHz() / (1000L * 256) - 1);
                    rmw(rt, reg(port(pin) + "_DIR"), 0, 1L << (pin % 16));
                    if ((rt.load(reg(t + "_CTRL"), 4) & 0x9) != 0x9) {
                        rt.store(reg(t + "_PSC"), 4, psc);
                        rt.store(reg(t + "_ARR"), 4, 255);
                    }
                    rt.store(reg(t + "_CCR1"), 4, duty == 255 ? 256 : duty);
                    rt.store(reg(t + "_CTRL"), 4, 0x9);
                    return Val.VOID;
                });
    }

    // ------------------------------------------------------------------ math & utilities

    private static void mathAndUtil(Builtins b) {
        String[] unary = {"sqrt", "sin", "cos", "tan", "asin", "acos", "atan", "exp", "log", "log10", "fabs", "floor", "ceil", "round"};
        for (String n : unary) {
            b.fn(n, DOUBLE, List.of(DOUBLE), 120, "Math library function (double).", (rt, a) -> Val.ofFloat(DOUBLE, switch (n) {
                case "sqrt" -> Math.sqrt(a[0].d);
                case "sin" -> Math.sin(a[0].d);
                case "cos" -> Math.cos(a[0].d);
                case "tan" -> Math.tan(a[0].d);
                case "asin" -> Math.asin(a[0].d);
                case "acos" -> Math.acos(a[0].d);
                case "atan" -> Math.atan(a[0].d);
                case "exp" -> Math.exp(a[0].d);
                case "log" -> Math.log(a[0].d);
                case "log10" -> Math.log10(a[0].d);
                case "fabs" -> Math.abs(a[0].d);
                case "floor" -> Math.floor(a[0].d);
                case "ceil" -> Math.ceil(a[0].d);
                default -> (double) Math.round(a[0].d);
            }));
        }
        b.fn("pow", DOUBLE, List.of(DOUBLE, DOUBLE), 200, "x to the power y.", (rt, a) -> Val.ofFloat(DOUBLE, Math.pow(a[0].d, a[1].d)));
        b.fn("atan2", DOUBLE, List.of(DOUBLE, DOUBLE), 200, "Angle of (x, y) in radians.", (rt, a) -> Val.ofFloat(DOUBLE, Math.atan2(a[0].d, a[1].d)));
        b.fn("fmod", DOUBLE, List.of(DOUBLE, DOUBLE), 80, "Floating-point remainder.", (rt, a) -> Val.ofFloat(DOUBLE, a[0].d % a[1].d));
        b.fn("abs", INT, List.of(INT), 2, "Absolute value of an int.", (rt, a) -> Val.ofInt(Math.abs((int) a[0].i)));
        b.fn("labs", LONG, List.of(LONG), 2, "Absolute value of a long.", (rt, a) -> Val.ofInt(LONG, Math.abs(a[0].i)));
        b.fn("map", LONG, List.of(LONG, LONG, LONG, LONG, LONG), 30,
                "Re-maps x from [inMin, inMax] to [outMin, outMax] with integer maths (Arduino map()).", (rt, a) -> {
                    long inSpan = a[2].i - a[1].i;
                    if (inSpan == 0) throw new RuntimeFault(null, 0, "map(): inMin and inMax are equal (division by zero).", "");
                    return Val.ofInt(LONG, LONG.normalize((a[0].i - a[1].i) * (a[4].i - a[3].i) / inSpan + a[3].i));
                });
        b.add(new Builtin(null, "random", LONG, List.of(), true, 20, "random(max) → 0..max-1, random(min, max) → min..max-1.", (rt, a) -> {
            State st = rt.state(State.class);
            if (a.length == 1) return Val.ofInt(LONG, a[0].i <= 0 ? 0 : (long) (st.random.nextDouble() * a[0].i));
            if (a.length == 2) return Val.ofInt(LONG, a[1].i <= a[0].i ? a[0].i : a[0].i + (long) (st.random.nextDouble() * (a[1].i - a[0].i)));
            throw new RuntimeFault(null, 0, "random() takes 1 or 2 arguments.", "");
        }));
        b.fn("randomSeed", VOID, List.of(ULONG), 4, "Seeds random().", (rt, a) -> { rt.state(State.class).random = new Random(a[0].i); return Val.VOID; });
        b.fn("rand", INT, List.of(), 20, "Pseudo-random 0..32767.", (rt, a) -> Val.ofInt(rt.state(State.class).random.nextInt(32768)));
        b.fn("srand", VOID, List.of(UINT), 4, "Seeds rand().", (rt, a) -> { rt.state(State.class).random = new Random(a[0].i); return Val.VOID; });
        CType charPtr = new CType.Ptr(CHAR);
        CType voidPtr = new CType.Ptr(VOID);
        b.fn("strlen", UINT, List.of(charPtr), 10, "Length of a string (bytes before the terminating 0).",
                (rt, a) -> { String s = rt.readString(a[0].i); rt.work(2L * s.length()); return Val.ofUInt(s.length()); });
        b.fn("strcmp", INT, List.of(charPtr, charPtr), 10, "Compares two strings: <0, 0 or >0.", (rt, a) ->
                Val.ofInt(Integer.signum(rt.readString(a[0].i).compareTo(rt.readString(a[1].i)))));
        b.fn("strcpy", charPtr, List.of(charPtr, charPtr), 10, "Copies a string including its terminating 0.", (rt, a) -> {
            String s = rt.readString(a[1].i);
            for (int i = 0; i < s.length(); i++) rt.store(a[0].i + i, 1, s.charAt(i));
            rt.store(a[0].i + s.length(), 1, 0);
            rt.work(3L * s.length());
            return Val.ofInt(charPtr, a[0].i);
        });
        b.fn("memset", voidPtr, List.of(voidPtr, INT, UINT), 10, "Fills n bytes with a value.", (rt, a) -> {
            for (long i = 0; i < a[2].i; i++) rt.store(a[0].i + i, 1, a[1].i);
            rt.work(a[2].i);
            return Val.ofInt(voidPtr, a[0].i);
        });
        b.fn("memcpy", voidPtr, List.of(voidPtr, voidPtr, UINT), 10, "Copies n bytes.", (rt, a) -> {
            for (long i = 0; i < a[2].i; i++) rt.store(a[0].i + i, 1, rt.load(a[1].i + i, 1));
            rt.work(2 * a[2].i);
            return Val.ofInt(voidPtr, a[0].i);
        });
        b.fn("atoi", INT, List.of(charPtr), 30, "Converts a decimal string to an int.", (rt, a) -> {
            String s = rt.readString(a[0].i).trim();
            int i = 0;
            while (i < s.length() && (Character.isDigit(s.charAt(i)) || (i == 0 && (s.charAt(i) == '-' || s.charAt(i) == '+')))) i++;
            try { return Val.ofInt(i == 0 ? 0 : Integer.parseInt(s.substring(0, i))); } catch (NumberFormatException e) { return Val.ofInt(0); }
        });
    }

    // ------------------------------------------------------------------ text output (printf / Serial via the UARTs)

    /** Configure a UART like Serial.begin(baud): BAUD = round(f / (16·baud)) − 1, CTRL = EN | TXEN | RXEN. */
    static void uartBegin(Runtime rt, int port, long baud) {
        if (baud <= 0) throw new RuntimeFault(null, 0, "Serial.begin(): the baud rate must be positive.", "e.g. Serial.begin(9600);");
        long div = Math.round(rt.mcu().clockHz() / (16.0 * baud)) - 1;
        if (div < 0 || div > 0xFFFF)
            throw new RuntimeFault(null, 0, "Serial.begin(" + baud + "): this baud rate cannot be reached at "
                    + rt.mcu().clockHz() / 1_000_000 + " MHz.", "Choose a standard rate such as 9600 or 115200.");
        rt.store(reg("UART" + port + "_BAUD"), 4, div);
        rt.store(reg("UART" + port + "_CTRL"), 4, 0x7);
        double actual = rt.mcu().clockHz() / (16.0 * (div + 1));
        double err = (actual - baud) / baud * 100;
        if (Math.abs(err) > 2.0)
            rt.warn(String.format("UART%d: %d baud is only reachable as %.0f baud (error %.1f %%). Receivers may misread characters.",
                    port, baud, actual, err));
    }

    /** Queue text in the UART's TX FIFO, waiting while it is full (as a real driver would). */
    static void uartPrint(Runtime rt, int port, String text) {
        String u = "UART" + port;
        if ((rt.load(reg(u + "_CTRL"), 4) & 3) != 3) {
            rt.warn("Serial" + (port == 1 ? "1" : "") + ".begin() was not called, so EmbedLab started UART" + port
                    + " at 9600 baud. Call Serial.begin(baud) in setup().");
            uartBegin(rt, port, 9600);
        }
        long bitCycles = 16L * (rt.load(reg(u + "_BAUD"), 4) + 1);
        for (int i = 0; i < text.length(); i++) {
            while ((rt.load(reg(u + "_STAT"), 4) & 1) == 0) rt.idle(bitCycles);
            rt.store(reg(u + "_DATA"), 4, text.charAt(i) & 0xFF);
            rt.work(4);
        }
    }

    private static void text(Builtins b) {
        CType charPtr = new CType.Ptr(CHAR);
        b.add(new Builtin(null, "printf", INT, List.of(charPtr), true, 200,
                "Formats text and queues it in UART0 (shown in the Serial Monitor).", (rt, a) -> {
                    String s = Printf.format(rt, rt.readString(a[0].i), a, 1);
                    uartPrint(rt, 0, s);
                    return Val.ofInt(s.length());
                }));
        b.fn("puts", INT, List.of(charPtr), 50, "Sends a string and a newline out of UART0.", (rt, a) -> {
            String s = rt.readString(a[0].i) + "\n";
            uartPrint(rt, 0, s);
            return Val.ofInt(s.length());
        });
        b.fn("putchar", INT, List.of(INT), 10, "Sends one character out of UART0.", (rt, a) -> {
            uartPrint(rt, 0, String.valueOf((char) (a[0].i & 0xFF)));
            return Val.ofInt(a[0].i);
        });
        b.add(new Builtin(null, "sprintf", INT, List.of(charPtr, charPtr), true, 200, "Formats text into a char array.", (rt, a) -> {
            String s = Printf.format(rt, rt.readString(a[1].i), a, 2);
            for (int i = 0; i < s.length(); i++) rt.store(a[0].i + i, 1, s.charAt(i));
            rt.store(a[0].i + s.length(), 1, 0);
            return Val.ofInt(s.length());
        }));
        for (String obj : List.of("Serial", "Serial1")) {
            int port = obj.equals("Serial") ? 0 : 1;
            String u = "UART" + port;
            b.addObject(obj);
            b.method(obj, "begin", VOID, List.of(ULONG), false, 20,
                    "Sets " + u + "_BAUD = f_clk / (16 × baud) − 1 and " + u + "_CTRL = EN | TXEN | RXEN (8N1).", (rt, a) -> {
                        uartBegin(rt, port, a[0].i);
                        return Val.VOID;
                    });
            b.method(obj, "print", VOID, List.of(Builtin.ANY), true, 40,
                    "Writes the value as text into " + u + "_DATA (numbers in decimal, floats with 2 decimals).",
                    (rt, a) -> { uartPrint(rt, port, Printf.printValue(rt, a)); return Val.VOID; });
            b.method(obj, "println", VOID, List.of(), true, 40, "Like print, then sends \\r\\n.",
                    (rt, a) -> { uartPrint(rt, port, (a.length == 0 ? "" : Printf.printValue(rt, a)) + "\r\n"); return Val.VOID; });
            b.method(obj, "write", INT, List.of(INT), false, 10, "Sends one raw byte.", (rt, a) -> {
                uartPrint(rt, port, String.valueOf((char) (a[0].i & 0xFF)));
                return Val.ofInt(1);
            });
            b.method(obj, "available", INT, List.of(), false, 6, "Bytes waiting in the RX FIFO (" + u + "_FIFO & 0x1F).",
                    (rt, a) -> Val.ofInt(rt.load(reg(u + "_FIFO"), 4) & 0x1F));
            b.method(obj, "read", INT, List.of(), false, 8, "Next byte from " + u + "_DATA, or -1 if none (RXNE = 0).", (rt, a) -> {
                if ((rt.load(reg(u + "_STAT"), 4) & 4) == 0) return Val.ofInt(-1);
                return Val.ofInt(rt.load(reg(u + "_DATA"), 4) & 0xFF);
            });
            b.method(obj, "flush", VOID, List.of(), false, 6, "Waits until every queued byte has been sent (TC = 1).", (rt, a) -> {
                long bitCycles = 16L * (rt.load(reg(u + "_BAUD"), 4) + 1);
                while ((rt.load(reg(u + "_CTRL"), 4) & 3) == 3 && (rt.load(reg(u + "_STAT"), 4) & 2) == 0) rt.idle(bitCycles);
                return Val.VOID;
            });
        }
    }

    // ------------------------------------------------------------------ analog (ADC / DAC)

    private static int adcChannel(int pin) {
        for (int c = 0; c < Vmcu.ADC_PIN.length; c++) if (Vmcu.ADC_PIN[c] == pin) return c;
        return -1;
    }

    private static void analog(Builtins b) {
        b.fn("analogRead", INT, List.of(INT), 20,
                "Selects the channel in ADC_CTRL, sets START, waits for EOC (112 cycles) and returns ADC_DATA (0–4095, or 0–1023 "
                        + "after analogReadResolution(10)).", (rt, a) -> {
                    int pin = checkPin(rt, a[0].i, "analogRead");
                    int ch = adcChannel(pin);
                    if (ch < 0) throw new RuntimeFault(null, 0, "analogRead(): " + Vmcu.pinName(pin) + " has no ADC channel.",
                            "Analog pins are A0–A3 (PA0–PA3) and A4–A7 (PC0–PC3).");
                    long ctrl = rt.load(reg("ADC_CTRL"), 4) & 0x100;            // keep the reference selection
                    rt.store(reg("ADC_STAT"), 4, 1);
                    rt.store(reg("ADC_CTRL"), 4, ctrl | 1 | 2 | ((long) ch << 4));
                    while ((rt.load(reg("ADC_STAT"), 4) & 1) == 0) rt.idle(16);
                    rt.store(reg("ADC_STAT"), 4, 1);
                    long v = rt.load(reg("ADC_DATA"), 4);
                    int bits = rt.state(State.class).adcBits;
                    return Val.ofInt(bits >= 12 ? v : v >> (12 - bits));
                });
        b.add(new Builtin(null, "pulseIn", ULONG, List.of(INT, INT), true, 20,
                "pulseIn(pin, HIGH|LOW[, timeout_us]): waits for the pin to reach the level, then returns how long (µs) it stays "
                        + "there, polling GPIOx_IN every microsecond. Returns 0 on timeout (default 1 s).", (rt, a) -> {
                    int pin = checkPin(rt, a[0].i, "pulseIn");
                    boolean want = a[1].i != 0;
                    long timeoutUs = a.length > 2 ? a[2].asLong() : 1_000_000;
                    long perUs = Math.max(1, rt.mcu().clockHz() / 1_000_000);
                    long in = reg(port(pin) + "_IN");
                    int bit = pin % 16;
                    long start = rt.mcu().cycles(), limit = start + timeoutUs * perUs;
                    // wait for any previous pulse to end, then for the pulse to start
                    while (((rt.load(in, 4) >> bit & 1) == 1) == want) { if (rt.mcu().cycles() > limit) return Val.ofInt(ULONG, 0); rt.idle(perUs); }
                    while (((rt.load(in, 4) >> bit & 1) == 1) != want) { if (rt.mcu().cycles() > limit) return Val.ofInt(ULONG, 0); rt.idle(perUs); }
                    long t0 = rt.mcu().cycles();
                    while (((rt.load(in, 4) >> bit & 1) == 1) == want) { if (rt.mcu().cycles() > limit) return Val.ofInt(ULONG, 0); rt.idle(perUs); }
                    return Val.ofInt(ULONG, (rt.mcu().cycles() - t0) / perUs);
                }));
        b.fn("analogReadResolution", VOID, List.of(INT), 2, "Sets the number of bits analogRead returns (1–12; default 12).", (rt, a) -> {
            rt.state(State.class).adcBits = (int) Math.max(1, Math.min(12, a[0].i));
            return Val.VOID;
        });
        b.fn("analogReference", VOID, List.of(INT), 4, "0 = VDD, 1 = internal 2.5 V (ADC_CTRL.VREF).", (rt, a) -> {
            rmw(rt, reg("ADC_CTRL"), 0x100, a[0].i != 0 ? 0x100 : 0);
            return Val.VOID;
        });
    }

    // ------------------------------------------------------------------ unsupported

    private static void unsupported(Builtins b) {
        String heap = "Dynamic memory is not supported in EmbedLab's C subset (and is usually avoided on small MCUs). "
                + "Use a global or static array instead.";
        for (String n : List.of("malloc", "calloc", "realloc", "free")) b.unsupported(n, heap);
        b.unsupported("scanf", "There is no keyboard on the VMCU. Read input with Serial.available()/Serial.read() instead.");
        b.unsupported("exit", "Embedded programs never exit. Use an endless loop: while (1) { }.");
    }
}
