package com.embedlab.mcu;

/**
 * A pending interrupt.
 *
 * @param id       identifies the source (stable per pin / timer / peripheral)
 * @param name     shown in the event log ("GPIO4 FALLING", "timer 0 alarm", "EINT0")
 * @param priority smaller = more urgent; an interrupt only preempts a less urgent one
 * @param handler  the user function registered with attachInterrupt()/timerAttachInterrupt() (an interpreter function
 *                 object), or null when the interpreter finds the handler by {@code vector}
 * @param vector   handler name for register-level targets (e.g. "EINT0" → the function marked as its IRQ handler)
 * @param arg      integer argument passed to the handler (Wire onReceive: number of bytes), or -1 for none
 */
public record Irq(int id, String name, int priority, Object handler, String vector, long arg) {

    public static Irq handler(int id, String name, int priority, Object handler) {
        return new Irq(id, name, priority, handler, null, -1);
    }
}
