package com.embedlab.clang;

import com.embedlab.clang.ast.Ast;
import com.embedlab.clang.ast.Ast.*;
import com.embedlab.clang.hal.VmcuHal;
import com.embedlab.clang.lex.Preprocessor;
import com.embedlab.clang.lex.Token;
import com.embedlab.clang.parse.Parser;
import com.embedlab.clang.rt.Builtins;
import com.embedlab.clang.sema.Sema;
import com.embedlab.vmcu.VmcuRegisters;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/** Build pipeline: preprocess → parse → semantic check → {@link Program}. */
public final class Compiler {
    private Compiler() {}

    public record Options(long clockHz, double vdd) {
        public static final Options DEFAULT = new Options(16_000_000, 3.3);
    }

    public static final String STDINT = """
            #ifndef _STDINT_H
            #define _STDINT_H
            typedef signed char int8_t;
            typedef unsigned char uint8_t;
            typedef short int16_t;
            typedef unsigned short uint16_t;
            typedef int int32_t;
            typedef unsigned int uint32_t;
            typedef long long int64_t;
            typedef unsigned long long uint64_t;
            typedef unsigned int size_t;
            typedef unsigned int uintptr_t;
            #define INT8_MIN (-128)
            #define INT8_MAX 127
            #define UINT8_MAX 255
            #define INT16_MIN (-32768)
            #define INT16_MAX 32767
            #define UINT16_MAX 65535
            #define INT32_MIN (-2147483647 - 1)
            #define INT32_MAX 2147483647
            #define UINT32_MAX 4294967295u
            #endif
            """;

    public static final String ARDUINO = """
            #ifndef ARDUINO_H
            #define ARDUINO_H
            #include "vmcu.h"
            typedef unsigned char byte;
            typedef bool boolean;
            #define PI 3.14159265358979323846
            #define min(a, b) ((a) < (b) ? (a) : (b))
            #define max(a, b) ((a) > (b) ? (a) : (b))
            #define constrain(x, lo, hi) ((x) < (lo) ? (lo) : ((x) > (hi) ? (hi) : (x)))
            #define bit(n) (1UL << (n))
            #define bitRead(value, n) (((value) >> (n)) & 1)
            #define bitSet(value, n) ((value) |= (1UL << (n)))
            #define bitClear(value, n) ((value) &= ~(1UL << (n)))
            #define bitWrite(value, n, b) ((b) ? bitSet(value, n) : bitClear(value, n))
            #define lowByte(w) ((uint8_t) ((w) & 0xff))
            #define highByte(w) ((uint8_t) ((w) >> 8))
            #endif
            """;

    /** Built-in headers available to every program. */
    public static Map<String, String> headers() {
        Map<String, String> h = new LinkedHashMap<>();
        h.put("vmcu.h", VmcuRegisters.header() + "\n#define DEC 10\n#define HEX 16\n#define OCT 8\n#define BIN 2\n");
        h.put("Arduino.h", ARDUINO);
        h.put("stdint.h", STDINT);
        h.put("stdbool.h", "/* bool, true and false are built into EmbedLab's C */\n");
        h.put("stdio.h", "/* printf, puts, putchar, sprintf — output goes to UART0 (Serial Monitor) */\n");
        h.put("string.h", "/* strlen, strcmp, strcpy, memset, memcpy */\n#include <stdint.h>\n");
        h.put("stdlib.h", "/* abs, labs, atoi, rand, srand */\n#include <stdint.h>\n#define RAND_MAX 32767\n");
        h.put("math.h", "#define M_PI 3.14159265358979323846\n");
        h.put("Wire.h", "/* Wire: I2C0 master (SCL PB8, SDA PB9) — built in */\n#include \"vmcu.h\"\n");
        h.put("SPI.h", "/* SPI: SPI0 master (SCK PB13, MISO PB14, MOSI PB15) — built in */\n#include \"vmcu.h\"\n");
        h.put("CAN.h", "/* CAN: CAN0 (TX PA12, RX PA11), arduino-CAN style API — built in */\n#include \"vmcu.h\"\n");
        h.put("avr/wdt.h", "/* watchdog: wdt_enable(ms), wdt_reset() — built in */\n#include \"vmcu.h\"\n");
        h.put("LiquidCrystal.h", "/* LiquidCrystal lcd(rs, en, d4, d5, d6, d7) — HD44780 in 4-bit mode, built in */\n#include \"vmcu.h\"\n");
        h.put("Servo.h", "/* Servo s; s.attach(PA6); s.write(90) — 50 Hz PWM on a timer pin, built in */\n#include \"vmcu.h\"\n");
        h.put("Stepper.h", "/* Stepper m(steps, in1, in2, in3, in4); m.setSpeed(rpm); m.step(n) — built in */\n#include \"vmcu.h\"\n");
        h.put("SSD1306.h", "/* SSD1306 display; display.begin(); display.print(...); display.display() — I2C OLED, built in */\n#include \"vmcu.h\"\n");
        h.put("Adafruit_SSD1306.h", "/* EmbedLab's built-in SSD1306 class has a simplified Adafruit-style API */\n#include \"SSD1306.h\"\n");
        return h;
    }

    public static Program compile(String mainFile, Function<String, String> files, Options opt) throws CompileException {
        return compile(mainFile, files, VmcuHal.create(), opt);
    }

    public static Program compile(String mainFile, Function<String, String> files, Builtins builtins, Options opt) throws CompileException {
        String src = files.apply(mainFile);
        if (src == null) throw new CompileException(Diagnostic.error(mainFile, 1, 1, "Source file '" + mainFile + "' was not found.",
                "Choose an existing file in the board's Program property."));
        Map<String, String> predefined = new HashMap<>();
        predefined.put("F_CPU", opt.clockHz() + "UL");
        predefined.put("__EMBEDLAB__", "1");
        predefined.put("__VMCU__", "1");
        predefined.put("VMCU_IO_MV", String.valueOf(Math.round(opt.vdd() * 1000)));
        Map<String, String> hdrs = headers();
        Preprocessor pp = new Preprocessor(Preprocessor.of(hdrs, name -> name.equals(mainFile) ? null : files.apply(name)), predefined);
        List<Token> tokens = pp.process(src, mainFile);
        Parser parser = new Parser(tokens, builtins.classes(), builtins.objects());
        Unit unit = parser.parse();
        Sema sema = new Sema(unit, builtins, parser.enumConstants(), parser.objectNames());
        sema.run();
        List<Diagnostic> warnings = new ArrayList<>(pp.warnings());
        warnings.addAll(sema.warnings());
        Map<String, Set<Integer>> lines = new HashMap<>();
        for (Ast.Function f : sema.functions().values()) if (f.body != null) collectLines(f.body, lines);
        for (Ast.Function f : sema.isrs().values()) collectLines(f.body, lines);
        List<Var> globals = new ArrayList<>(sema.globals().values());
        for (Var v : unit.globals) if (v.isStatic && !globals.contains(v)) globals.add(v);
        return new Program(mainFile, unit, sema.functions(), sema.isrs(), globals, sema.globalsEnd(), sema.flashBytes(),
                sema.codeSizeEstimate(), warnings, builtins, lines);
    }

    private static void collectLines(Stmt s, Map<String, Set<Integer>> out) {
        if (s == null) return;
        switch (s) {
            case Block b -> b.stmts.forEach(x -> collectLines(x, out));
            case If i -> { add(out, s); collectLines(i.then, out); collectLines(i.otherwise, out); }
            case While w -> { add(out, s); collectLines(w.body, out); }
            case DoWhile d -> { add(out, s); collectLines(d.body, out); }
            case For f -> { add(out, s); collectLines(f.init, out); collectLines(f.body, out); }
            case Switch sw -> { add(out, s); collectLines(sw.body, out); }
            case ExprStmt e -> add(out, s);
            case DeclStmt d -> add(out, s);
            case Return r -> add(out, s);
            default -> { }
        }
    }

    private static void add(Map<String, Set<Integer>> out, Stmt s) {
        out.computeIfAbsent(s.file, k -> new HashSet<>()).add(s.line);
    }
}
