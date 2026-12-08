package com.embedlab.vmcu;

/** VMCU interrupt numbers (vector table order). Lower priority value = more urgent; ties go to the lower IRQ number. */
public enum Irq {
    EXTI0("EXTI line 0"), EXTI1("EXTI line 1"), EXTI2("EXTI line 2"), EXTI3("EXTI line 3"),
    EXTI4_15("EXTI lines 4–15 (shared)"),
    TIM0("Timer 0 update / compare"), TIM1("Timer 1 update / compare"), TIM2("Timer 2 update / compare"),
    TIM3("Timer 3 update / compare"),
    ADC("ADC conversion complete"), UART0("UART0 receive / transmit"), UART1("UART1 receive / transmit"),
    SPI0("SPI0 transfer complete"), I2C0("I2C0 event"), CAN0("CAN0 message"), DMA("DMA transfer complete"),
    WDT("Watchdog early warning");

    public final String description;

    Irq(String d) { description = d; }

    public int number() { return ordinal(); }

    /** Vector name used by {@code ISR(NAME_vect)}. */
    public String vector() { return name() + "_vect"; }

    public static Irq forExtiLine(int line) {
        return switch (line) {
            case 0 -> EXTI0;
            case 1 -> EXTI1;
            case 2 -> EXTI2;
            case 3 -> EXTI3;
            default -> EXTI4_15;
        };
    }

    public static Irq byVector(String v) {
        String n = v.endsWith("_vect") ? v.substring(0, v.length() - 5) : v;
        for (Irq i : values()) if (i.name().equals(n)) return i;
        return null;
    }
}
