package com.embedlab.clang.rt;

import com.embedlab.clang.ast.CType;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Registry of builtin functions, builtin objects (Serial, Wire...) and classes (Servo, LiquidCrystal...). */
public final class Builtins {
    private final Map<String, Builtin> byKey = new LinkedHashMap<>();
    private final Set<String> objects = new LinkedHashSet<>();
    private final Set<String> classes = new LinkedHashSet<>();
    /** Functions that are recognised but deliberately unsupported, with the explanation to show. */
    private final Map<String, String> unsupported = new LinkedHashMap<>();

    public Builtins add(Builtin b) {
        byKey.put(b.key(), b);
        if (b.object() != null) objects.add(b.object());
        return this;
    }

    public Builtins fn(String name, CType ret, List<CType> params, int cycles, String doc, Builtin.Impl impl) {
        return add(new Builtin(null, name, ret, params, false, cycles, doc, impl));
    }

    public Builtins method(String obj, String name, CType ret, List<CType> params, boolean variadic, int cycles, String doc, Builtin.Impl impl) {
        return add(new Builtin(obj, name, ret, params, variadic, cycles, doc, impl));
    }

    public void addObject(String name) { objects.add(name); }
    public void addClass(String name) { classes.add(name); }
    public void unsupported(String name, String explanation) { unsupported.put(name, explanation); }

    public Builtin get(String object, String name) { return byKey.get(object == null ? name : object + "." + name); }
    public Collection<Builtin> all() { return byKey.values(); }
    public Set<String> objects() { return objects; }
    public Set<String> classes() { return classes; }
    public String unsupportedReason(String name) { return unsupported.get(name); }
}
