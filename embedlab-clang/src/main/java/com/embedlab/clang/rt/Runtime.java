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

    /** Call a user callback: byte[] arguments are copied to the stack and passed as pointers, Numbers as integers. */
    default void callWith(Ast.Function f, Object... args) { throw new UnsupportedOperationException(); }

    /** Read a NUL-terminated string from memory. */
    String readString(long address);

    /** Read/write memory through the bus (traced when it touches registers). */
    long load(long address, int size);
    void store(long address, int size, long value);

    /** A runtime warning shown in the console (once per message). */
    void warn(String message);

    /** Name of the object a class method is called on (e.g. "lcd" for lcd.print()); null for plain functions. */
    default String self() { return null; }

    /** 64 bytes of RAM the libraries may use for returned strings (WiFi.localIP() …); overwritten by the next such call. */
    default long scratch() { throw new UnsupportedOperationException(); }

}
