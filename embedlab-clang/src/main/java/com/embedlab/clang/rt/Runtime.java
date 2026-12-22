package com.embedlab.clang.rt;

import com.embedlab.clang.ast.Ast;
import com.embedlab.mcu.McuCore;

/** What builtin implementations can use while a program runs. */
public interface Runtime {
    McuCore mcu();

    /** Per-run HAL state (attachInterrupt table, serial buffers, objects...). */
    <T> T state(Class<T> type);

    /** Spend cycles doing nothing useful except servicing interrupts (delay loops). */
    void idle(long cycles);

    /** Add cycles of CPU work. */
    void work(long cycles);

    /** Call a user function (used for attachInterrupt handlers). */
    void call(Ast.Function f);

    /** Read a NUL-terminated string from memory. */
    String readString(long address);

    /** Read/write memory through the bus (traced when it touches registers). */
    long load(long address, int size);
    void store(long address, int size, long value);

    /** A runtime warning shown in the console (once per message). */
    void warn(String message);

    /** Name of the object a class method is called on (e.g. "lcd" for lcd.print()); null for plain functions. */
    default String self() { return null; }

}
