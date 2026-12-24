package com.embedlab.clang;

import com.embedlab.clang.hal.ArduinoHal;
import com.embedlab.clang.hal.NetLib;
import com.embedlab.clang.interp.CostModel;
import com.embedlab.mcu.BoardProfile;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/** The toolchains of the boards: headers, predefined macros, library builtins and cost model. */
public final class Targets {
    private Targets() {}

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

    /** C library headers every target has. */
    public static Map<String, String> commonHeaders() {
        Map<String, String> h = new LinkedHashMap<>();
        h.put("stdint.h", STDINT);
        h.put("stdbool.h", "/* bool, true and false are built into EmbedLab's C */\n");
        h.put("stdio.h", "/* printf, puts, putchar, sprintf, snprintf — built in */\n#include <stdint.h>\n");
        h.put("string.h", "/* strlen, strcmp, strcpy, strcat, memset, memcpy — built in */\n#include <stdint.h>\n");
        h.put("stdlib.h", "/* abs, labs, atoi, atof, rand, srand */\n#include <stdint.h>\n#define RAND_MAX 32767\n");
        h.put("math.h", "#define M_PI 3.14159265358979323846\n#define M_E 2.7182818284590452354\n");
        return h;
    }

    private static final Map<String, Target> CACHE = new java.util.concurrent.ConcurrentHashMap<>();

    /** ESP32 DevKit V1 or Arduino Uno (Arduino core, C++ rules). */
    public static Target arduino(BoardProfile p) {
        return CACHE.computeIfAbsent(p.id, k -> buildArduino(p));
    }

    private static Target buildArduino(BoardProfile p) {
        Map<String, String> h = commonHeaders();
        h.put("Arduino.h", ArduinoHal.arduinoHeader(p));
        h.put("Wire.h", "/* Wire: I2C on SDA " + p.sda + " / SCL " + p.scl + " — built in */\n#include <Arduino.h>\n");
        if (p.isEsp32()) {
            h.put("Preferences.h", "/* Preferences: non-volatile key/value storage (NVS) — built in */\n#include <Arduino.h>\n");
            h.put("WiFi.h", "/* WiFi: simulated access point — built in */\n#ifndef WIFI_H\n#define WIFI_H\n#include <Arduino.h>\n"
                    + NetLib.WIFI_DEFINES + "#endif\n");
            h.put("PubSubClient.h", "/* PubSubClient: MQTT client on the simulated broker — built in */\n#ifndef PUBSUBCLIENT_H\n"
                    + "#define PUBSUBCLIENT_H\n#include <WiFi.h>\n" + NetLib.MQTT_DEFINES + "#endif\n");
        } else {
            h.put("Preferences.h", "#error Preferences (NVS) is an ESP32 library; the Arduino Uno has EEPROM instead (not used in 25CS211).\n");
            h.put("WiFi.h", "#error The Arduino Uno has no Wi-Fi radio. Use the ESP32 DevKit for Wi-Fi and MQTT (Exp 6).\n");
            h.put("PubSubClient.h", "#error PubSubClient needs Wi-Fi: use the ESP32 DevKit (the Arduino Uno has no Wi-Fi radio).\n");
        }
        Map<String, String> pre = new LinkedHashMap<>();
        pre.put("F_CPU", p.clockHz + "UL");
        pre.put("ARDUINO", "10819");
        pre.put("__EMBEDLAB__", "1");
        if (p.isEsp32()) {
            pre.put("ESP32", "1");
            pre.put("ARDUINO_ARCH_ESP32", "1");
            pre.put("ESP_ARDUINO_VERSION_MAJOR", "3");
        } else {
            pre.put("ARDUINO_ARCH_AVR", "1");
            pre.put("ARDUINO_AVR_UNO", "1");
            pre.put("__AVR_ATmega328P__", "1");
        }
        CostModel costs = p.isEsp32() ? CostModel.ESP32 : CostModel.UNO;
        return new Target(p.id, p.displayName, p.clockHz, p.vdd, p.memory, Map.copyOf(h), Map.copyOf(pre),
                () -> ArduinoHal.create(p), costs, Set.of(), true);
    }

    /**
     * NXP LPC2148 (ARM7TDMI-S, 60 MHz), register-level C: lpc214x.h, printf to UART0, IRQ handlers marked
     * __attribute__((interrupt("IRQ"))) and dispatched by the VIC (any handler name), GCC-style inline ARM assembly.
     */
    public static Target lpc2148() {
        return CACHE.computeIfAbsent("lpc2148", k -> {
            Map<String, String> h = commonHeaders();
            String regs = com.embedlab.mcu.lpc.Lpc2148Mcu.header();
            h.put("lpc214x.h", regs);
            h.put("LPC214x.h", regs);
            h.put("LPC214X.h", regs);
            h.put("lpc21xx.h", regs);
            Map<String, String> pre = new LinkedHashMap<>();
            pre.put("__arm__", "1");
            pre.put("__ARM_ARCH_4T__", "1");
            pre.put("__EMBEDLAB__", "1");
            pre.put("LPC2148", "1");
            pre.put("CCLK", com.embedlab.mcu.lpc.Lpc2148Mcu.CCLK + "UL");
            return new Target("lpc2148", "LPC2148 (ARM7TDMI-S)", com.embedlab.mcu.lpc.Lpc2148Mcu.CCLK, 3.3, com.embedlab.mcu.lpc.Lpc2148Mcu.MAP,
                    Map.copyOf(h), Map.copyOf(pre), com.embedlab.clang.hal.Lpc2148Hal::create, CostModel.ARM7, null, false);
        });
    }

    /** Forget cached targets (after a library extension was registered). */
    public static void reset() { CACHE.clear(); }
}
