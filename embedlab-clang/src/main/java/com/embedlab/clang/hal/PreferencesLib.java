package com.embedlab.clang.hal;

import com.embedlab.clang.ast.CType;
import com.embedlab.clang.interp.RuntimeFault;
import com.embedlab.clang.rt.Builtin;
import com.embedlab.clang.rt.Builtins;
import com.embedlab.clang.rt.Runtime;
import com.embedlab.clang.rt.Val;
import com.embedlab.mcu.ArduinoMcu;
import com.embedlab.mcu.Nvs;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static com.embedlab.clang.ast.CType.*;

/**
 * Arduino-ESP32 Preferences: key/value storage in the NVS flash partition. Values survive Reset and Power cycle.
 * A flash write takes ≈ 2 ms of CPU time (writes of an unchanged value are skipped, as in the real NVS library).
 */
public final class PreferencesLib {
    private PreferencesLib() {}

    static final String CLASS = "Preferences";

    /** Namespace opened by each Preferences object (object name → namespace / read-only flag). */
    public static final class State {
        public State() {}
        final Map<String, String> ns = new HashMap<>();
        final Map<String, Boolean> readOnly = new HashMap<>();
    }

    private static Nvs nvs(Runtime rt) { return ((ArduinoMcu) rt.mcu()).nvs(); }

    private static String ns(Runtime rt, String fn) {
        String n = rt.state(State.class).ns.get(rt.self());
        if (n == null) {
            rt.warn(rt.self() + "." + fn + "() before " + rt.self() + ".begin(\"namespace\") — nothing is read or stored.");
            return null;
        }
        return n;
    }

    private static boolean writable(Runtime rt, String fn) {
        if (Boolean.TRUE.equals(rt.state(State.class).readOnly.get(rt.self()))) {
            rt.warn(rt.self() + "." + fn + "(): the namespace was opened read-only (begin(name, true)); nothing is stored.");
            return false;
        }
        return true;
    }

    private static String key(Runtime rt, Val v) {
        String k = rt.readString(v.i);
        if (k.length() > 15) throw new RuntimeFault(null, 0, "Preferences key \"" + k + "\" is longer than 15 characters.", "NVS keys are at most 15 characters.");
        return k;
    }

    private static void put(Builtins b, String name, CType type, String typeName) {
        CType charPtr = new CType.Ptr(CHAR);
        b.method(CLASS, name, UINT, List.of(charPtr, type), false, 200, "Stores a " + typeName + " under the key in the open namespace "
                + "(survives power loss). Returns the number of bytes stored, 0 on failure.", (rt, a) -> {
            String n = ns(rt, name);
            if (n == null || !writable(rt, name)) return Val.ofUInt(0);
            String value = type.isFloat() ? Float.toString((float) a[1].d) : Long.toString(a[1].i);
            if (nvs(rt).put(n, key(rt, a[0]), typeName, value)) rt.idle(rt.mcu().clockHz() / 500);       // ≈ 2 ms flash write
            return Val.ofUInt(type.size());
        });
    }

    private static void get(Builtins b, String name, CType type, String typeName) {
        CType charPtr = new CType.Ptr(CHAR);
        b.add(new Builtin(CLASS, name, type, List.of(charPtr), true, 120, "Reads the " + typeName
                + " stored under the key, or the default value (second argument, else 0) if it does not exist.", (rt, a) -> {
            String n = ns(rt, name);
            double defD = a.length > 1 ? a[1].asDouble() : 0;
            long defI = a.length > 1 ? a[1].asLong() : 0;
            Nvs.Entry e = n == null ? null : nvs(rt).get(n, key(rt, a[0]));
            if (e != null && !e.type.equals(typeName)) {
                rt.warn(rt.self() + "." + name + "(\"" + rt.readString(a[0].i) + "\"): the key holds a " + e.type + ", not a " + typeName
                        + " — the default is returned.");
                e = null;
            }
            if (type.isFloat()) return Val.ofFloat(type, e == null ? defD : Double.parseDouble(e.value));
            return Val.ofInt(type, e == null ? defI : ((CType.Int) type).normalize(Long.parseLong(e.value)));
        }));
    }

    static void install(Builtins b) {
        b.addClass(CLASS);
        CType charPtr = new CType.Ptr(CHAR);
        b.add(new Builtin(CLASS, "begin", BOOL, List.of(charPtr), true, 400,
                "Opens a namespace (max 15 characters) in NVS; begin(name, true) opens it read-only.", (rt, a) -> {
                    String n = rt.readString(a[0].i);
                    if (n.isEmpty() || n.length() > 15) throw new RuntimeFault(null, 0, "Preferences namespace \"" + n + "\" must be 1–15 characters.", "");
                    State s = rt.state(State.class);
                    s.ns.put(rt.self(), n);
                    s.readOnly.put(rt.self(), a.length > 1 && a[1].i != 0);
                    return Val.ofInt(BOOL, 1);
                }));
        b.method(CLASS, "end", VOID, List.of(), false, 40, "Closes the namespace.", (rt, a) -> { rt.state(State.class).ns.remove(rt.self()); return Val.VOID; });
        b.method(CLASS, "clear", BOOL, List.of(), false, 400, "Deletes every key in the open namespace.", (rt, a) -> {
            String n = ns(rt, "clear");
            if (n == null || !writable(rt, "clear")) return Val.ofInt(BOOL, 0);
            nvs(rt).clear(n);
            rt.idle(rt.mcu().clockHz() / 200);
            return Val.ofInt(BOOL, 1);
        });
        b.method(CLASS, "remove", BOOL, List.of(charPtr), false, 300, "Deletes one key.", (rt, a) -> {
            String n = ns(rt, "remove");
            return Val.ofInt(BOOL, n != null && writable(rt, "remove") && nvs(rt).remove(n, key(rt, a[0])) ? 1 : 0);
        });
        b.method(CLASS, "isKey", BOOL, List.of(charPtr), false, 80, "True if the key exists in the open namespace.", (rt, a) -> {
            String n = ns(rt, "isKey");
            return Val.ofInt(BOOL, n != null && nvs(rt).get(n, key(rt, a[0])) != null ? 1 : 0);
        });
        b.method(CLASS, "freeEntries", UINT, List.of(), false, 80, "Free NVS entries left.", (rt, a) -> Val.ofUInt(nvs(rt).freeEntries()));
        put(b, "putFloat", FLOAT, "float");
        get(b, "getFloat", FLOAT, "float");
        put(b, "putInt", INT, "int");
        get(b, "getInt", INT, "int");
        put(b, "putUInt", UINT, "uint");
        get(b, "getUInt", UINT, "uint");
        put(b, "putLong", LONG, "long");
        get(b, "getLong", LONG, "long");
        put(b, "putULong", ULONG, "ulong");
        get(b, "getULong", ULONG, "ulong");
        put(b, "putBool", BOOL, "bool");
        get(b, "getBool", BOOL, "bool");
        b.method(CLASS, "putString", UINT, List.of(charPtr, charPtr), false, 300, "Stores a text string under the key.", (rt, a) -> {
            String n = ns(rt, "putString");
            if (n == null || !writable(rt, "putString")) return Val.ofUInt(0);
            String v = rt.readString(a[1].i);
            if (nvs(rt).put(n, key(rt, a[0]), "string", v)) rt.idle(rt.mcu().clockHz() / 500);
            return Val.ofUInt(v.length());
        });
        b.method(CLASS, "getString", UINT, List.of(charPtr, charPtr, UINT), false, 200,
                "getString(key, buffer, maxLen): copies the stored text into buffer (0-terminated); returns its length, 0 if missing.", (rt, a) -> {
                    String n = ns(rt, "getString");
                    Nvs.Entry e = n == null ? null : nvs(rt).get(n, key(rt, a[0]));
                    if (e == null || !e.type.equals("string")) { if (a[2].i > 0) rt.store(a[1].i, 1, 0); return Val.ofUInt(0); }
                    return Val.ofUInt(CommonLib.writeString(rt, a[1].i, e.value, a[2].i));
                });
    }

    @SuppressWarnings("unused")
    private static String lower(String s) { return s.toLowerCase(Locale.ROOT); }
}
