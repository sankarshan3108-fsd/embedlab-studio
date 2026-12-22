package com.embedlab.clang;

import com.embedlab.clang.interp.CostModel;
import com.embedlab.clang.rt.Builtins;
import com.embedlab.mcu.MemoryMap;

import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Everything the compiler needs to know about the board a program runs on.
 *
 * @param isrVectors   names accepted in ISR(...) / __attribute__((interrupt)) handlers; null = any name
 * @param cpp          true for Arduino sketches (C++ rules: const int can size an array, range-based for)
 */
public record Target(String id, String displayName, long clockHz, double vdd, MemoryMap memory, Map<String, String> headers,
                     Map<String, String> predefined, Supplier<Builtins> builtins, CostModel costs, Set<String> isrVectors,
                     boolean cpp) {
}
