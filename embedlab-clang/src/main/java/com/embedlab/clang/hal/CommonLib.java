package com.embedlab.clang.hal;

import com.embedlab.clang.ast.CType;
import com.embedlab.clang.interp.RuntimeFault;
import com.embedlab.clang.rt.Builtin;
import com.embedlab.clang.rt.Builtins;
import com.embedlab.clang.rt.Runtime;
import com.embedlab.clang.rt.Val;

import java.util.List;
import java.util.Random;
import java.util.function.BiConsumer;

import static com.embedlab.clang.ast.CType.*;

/** The parts of the C library every board shares: math.h, string.h, stdlib.h and the printf family. */
public final class CommonLib {
    private CommonLib() {}

    public static final class State {
        Random random = new Random(1);
    }

    /** round() of math.h and Arduino: halves go away from zero (round(-2.5) = -3). */
    public static double roundHalfAway(double v) { return v >= 0 ? Math.floor(v + 0.5) : Math.ceil(v - 0.5); }

    /**
     * @param console where printf/puts/putchar write (Serial on Arduino boards, UART0 on the LPC2148)
     */
    public static void install(Builtins b, BiConsumer<Runtime, String> console) {
        math(b);
        strings(b);
        printf(b, console);
        String heap = "Dynamic memory is not supported in EmbedLab's C subset (and is usually avoided on small MCUs). "
                + "Use a global or static array instead.";
        for (String n : List.of("malloc", "calloc", "realloc", "free")) b.unsupported(n, heap);
        b.unsupported("scanf", "A microcontroller has no keyboard. Read input from the serial port instead (Serial.available() / Serial.read()).");
        b.unsupported("exit", "Embedded programs never exit. Use an endless loop: while (1) { }.");
    }

    private static void math(Builtins b) {
        String[] unary = {"sqrt", "sin", "cos", "tan", "asin", "acos", "atan", "exp", "log", "log10", "fabs", "floor", "ceil", "round", "trunc"};
        for (String n : unary) {
            b.fn(n, DOUBLE, List.of(DOUBLE), 120, "math.h " + n + "() (double).", (rt, a) -> Val.ofFloat(DOUBLE, unary(n, a[0].d)));
            b.fn(n + "f", FLOAT, List.of(FLOAT), 40, "math.h " + n + "f() (float).", (rt, a) -> Val.ofFloat(FLOAT, (float) unary(n, a[0].d)));
        }
        b.fn("pow", DOUBLE, List.of(DOUBLE, DOUBLE), 200, "x to the power y.", (rt, a) -> Val.ofFloat(DOUBLE, Math.pow(a[0].d, a[1].d)));
        b.fn("powf", FLOAT, List.of(FLOAT, FLOAT), 80, "x to the power y (float).", (rt, a) -> Val.ofFloat(FLOAT, (float) Math.pow(a[0].d, a[1].d)));
        b.fn("atan2", DOUBLE, List.of(DOUBLE, DOUBLE), 200, "Angle of (x, y) in radians.", (rt, a) -> Val.ofFloat(DOUBLE, Math.atan2(a[0].d, a[1].d)));
        b.fn("fmod", DOUBLE, List.of(DOUBLE, DOUBLE), 80, "Floating-point remainder.", (rt, a) -> Val.ofFloat(DOUBLE, a[0].d % a[1].d));
        b.fn("labs", LONG, List.of(LONG), 2, "Absolute value of a long.", (rt, a) -> Val.ofInt(LONG, Math.abs(a[0].i)));
        b.fn("rand", INT, List.of(), 20, "Pseudo-random 0..32767.", (rt, a) -> Val.ofInt(rt.state(State.class).random.nextInt(32768)));
        b.fn("srand", VOID, List.of(UINT), 4, "Seeds rand().", (rt, a) -> { rt.state(State.class).random = new Random(a[0].i); return Val.VOID; });
    }

    private static double unary(String n, double x) {
        return switch (n) {
            case "sqrt" -> Math.sqrt(x);
            case "sin" -> Math.sin(x);
            case "cos" -> Math.cos(x);
            case "tan" -> Math.tan(x);
            case "asin" -> Math.asin(x);
            case "acos" -> Math.acos(x);
            case "atan" -> Math.atan(x);
            case "exp" -> Math.exp(x);
            case "log" -> Math.log(x);
            case "log10" -> Math.log10(x);
            case "fabs" -> Math.abs(x);
            case "floor" -> Math.floor(x);
            case "ceil" -> Math.ceil(x);
            case "trunc" -> x < 0 ? Math.ceil(x) : Math.floor(x);
            default -> roundHalfAway(x);
        };
    }

    private static void strings(Builtins b) {
        CType charPtr = new CType.Ptr(CHAR);
        CType voidPtr = new CType.Ptr(VOID);
        b.fn("strlen", UINT, List.of(charPtr), 10, "Length of a string (bytes before the terminating 0).",
                (rt, a) -> { String s = rt.readString(a[0].i); rt.work(2L * s.length()); return Val.ofUInt(s.length()); });
        b.fn("strcmp", INT, List.of(charPtr, charPtr), 10, "Compares two strings: <0, 0 or >0.", (rt, a) ->
                Val.ofInt(Integer.signum(rt.readString(a[0].i).compareTo(rt.readString(a[1].i)))));
        b.fn("strncmp", INT, List.of(charPtr, charPtr, UINT), 10, "Compares at most n characters.", (rt, a) -> {
            String x = rt.readString(a[0].i), y = rt.readString(a[1].i);
            int n = (int) a[2].i;
            return Val.ofInt(Integer.signum(x.substring(0, Math.min(n, x.length())).compareTo(y.substring(0, Math.min(n, y.length())))));
        });
        b.fn("strcpy", charPtr, List.of(charPtr, charPtr), 10, "Copies a string including its terminating 0.", (rt, a) -> {
            String s = rt.readString(a[1].i);
            writeString(rt, a[0].i, s, Long.MAX_VALUE);
            return Val.ofInt(charPtr, a[0].i);
        });
        b.fn("strncpy", charPtr, List.of(charPtr, charPtr, UINT), 10, "Copies at most n characters (pads with 0).", (rt, a) -> {
            String s = rt.readString(a[1].i);
            for (long i = 0; i < a[2].i; i++) rt.store(a[0].i + i, 1, i < s.length() ? s.charAt((int) i) : 0);
            return Val.ofInt(charPtr, a[0].i);
        });
        b.fn("strcat", charPtr, List.of(charPtr, charPtr), 10, "Appends a string.", (rt, a) -> {
            String d = rt.readString(a[0].i), s = rt.readString(a[1].i);
            writeString(rt, a[0].i + d.length(), s, Long.MAX_VALUE);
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
        b.fn("atoi", INT, List.of(charPtr), 30, "Converts a decimal string to an int.", (rt, a) -> Val.ofInt(parseLeadingInt(rt.readString(a[0].i))));
        b.fn("atol", LONG, List.of(charPtr), 30, "Converts a decimal string to a long.", (rt, a) -> Val.ofInt(LONG, parseLeadingInt(rt.readString(a[0].i))));
        b.fn("atof", DOUBLE, List.of(charPtr), 60, "Converts a string to a double.", (rt, a) -> {
            String s = rt.readString(a[0].i).trim();
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("^[-+]?([0-9]*[.])?[0-9]+([eE][-+]?[0-9]+)?").matcher(s);
            return Val.ofFloat(DOUBLE, m.find() ? Double.parseDouble(m.group()) : 0);
        });
    }

    static long parseLeadingInt(String s) {
        s = s.trim();
        int i = 0;
        while (i < s.length() && (Character.isDigit(s.charAt(i)) || (i == 0 && (s.charAt(i) == '-' || s.charAt(i) == '+')))) i++;
        try { return i == 0 ? 0 : Long.parseLong(s.substring(0, i)); } catch (NumberFormatException e) { return 0; }
    }

    /** Writes s plus a terminating 0, at most limit bytes in total; returns the number of characters written. */
    static int writeString(Runtime rt, long addr, String s, long limit) {
        if (limit <= 0) return 0;
        int n = (int) Math.min(s.length(), limit - 1);
        for (int i = 0; i < n; i++) rt.store(addr + i, 1, s.charAt(i) & 0xFF);
        rt.store(addr + n, 1, 0);
        rt.work(2L * n);
        return n;
    }

    private static void printf(Builtins b, BiConsumer<Runtime, String> console) {
        CType charPtr = new CType.Ptr(CHAR);
        b.add(new Builtin(null, "printf", INT, List.of(charPtr), true, 200,
                "Formats text (%d %u %ld %lu %f %.2f %02X %s …) and sends it to the console.", (rt, a) -> {
                    String s = Printf.format(rt, rt.readString(a[0].i), a, 1);
                    console.accept(rt, s);
                    return Val.ofInt(s.length());
                }));
        b.fn("puts", INT, List.of(charPtr), 50, "Sends a string and a newline to the console.", (rt, a) -> {
            String s = rt.readString(a[0].i) + "\n";
            console.accept(rt, s);
            return Val.ofInt(s.length());
        });
        b.fn("putchar", INT, List.of(INT), 10, "Sends one character to the console.", (rt, a) -> {
            console.accept(rt, String.valueOf((char) (a[0].i & 0xFF)));
            return Val.ofInt(a[0].i);
        });
        b.add(new Builtin(null, "sprintf", INT, List.of(charPtr, charPtr), true, 200, "Formats text into a char array.", (rt, a) -> {
            String s = Printf.format(rt, rt.readString(a[1].i), a, 2);
            writeString(rt, a[0].i, s, Long.MAX_VALUE);
            return Val.ofInt(s.length());
        }));
        b.add(new Builtin(null, "snprintf", INT, List.of(charPtr, UINT, charPtr), true, 200,
                "Formats text into a buffer of n bytes (always 0-terminated, truncated if too long); returns the full length.", (rt, a) -> {
                    String s = Printf.format(rt, rt.readString(a[2].i), a, 3);
                    long n = a[1].i;
                    if (n > 0) {
                        int w = writeString(rt, a[0].i, s, n);
                        if (w < s.length()) rt.warn("snprintf() truncated \"" + s + "\" to " + w + " characters to fit the " + n + "-byte buffer.");
                    }
                    return Val.ofInt(s.length());
                }));
    }

    /** A friendly runtime error for HAL argument problems. */
    public static RuntimeFault fault(String msg, String hint) { return new RuntimeFault(null, 0, msg, hint); }
}
