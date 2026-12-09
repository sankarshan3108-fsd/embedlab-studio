package com.embedlab.vmcu;

import com.embedlab.vmcu.RegisterDef.Access;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.embedlab.vmcu.RegisterDef.f;

/** The documented VMCU register map and the generated {@code vmcu.h} header. */
public final class VmcuRegisters {
    private VmcuRegisters() {}

    private static final List<RegisterDef> ALL;
    private static final Map<String, RegisterDef> BY_NAME = new LinkedHashMap<>();
    private static final Map<Long, RegisterDef> BY_ADDR = new LinkedHashMap<>();

    static {
        List<RegisterDef> r = new ArrayList<>();
        for (int p = 0; p < 3; p++) {
            char port = (char) ('A' + p);
            long b = Vmcu.GPIO_BASE + p * 0x400L;
            String per = "GPIO" + port;
            r.add(new RegisterDef(per + "_DIR", b, Access.RW, 0, "Direction: 1 = output, 0 = input (one bit per pin).",
                    RegisterDef.perPin("DIR", "P" + port + "{n} direction"), per));
            r.add(new RegisterDef(per + "_OUT", b + 4, Access.RW, 0, "Output latch: level driven on output pins.",
                    RegisterDef.perPin("OUT", "P" + port + "{n} output level"), per));
            r.add(new RegisterDef(per + "_IN", b + 8, Access.RO, 0, "Input data: logic level seen on each pin.",
                    RegisterDef.perPin("IN", "P" + port + "{n} input level"), per));
            List<RegisterDef.Field> pupd = new ArrayList<>();
            for (int i = 0; i < 16; i++) pupd.add(f("PUPD" + i, 2 * i, 2, "P" + port + i + ": 00 none, 01 pull-up, 10 pull-down"));
            r.add(new RegisterDef(per + "_PUPD", b + 0x0C, Access.RW, 0, "Pull-up/pull-down: 2 bits per pin (00 none, 01 up, 10 down).", pupd, per));
            r.add(new RegisterDef(per + "_SET", b + 0x10, Access.WO, 0, "Atomic set: writing 1 to a bit sets that OUT bit (no read-modify-write).",
                    RegisterDef.perPin("SET", "set P" + port + "{n}"), per));
            r.add(new RegisterDef(per + "_CLR", b + 0x14, Access.WO, 0, "Atomic clear: writing 1 to a bit clears that OUT bit.",
                    RegisterDef.perPin("CLR", "clear P" + port + "{n}"), per));
        }
        for (int t = 0; t < 4; t++) {
            long b = Vmcu.TIM_BASE + t * 0x400L;
            String per = "TIM" + t;
            String chPin = Vmcu.pinName(Vmcu.TIMER_PIN[t]);
            r.add(new RegisterDef(per + "_CTRL", b, Access.RW, 0, "Control. Channel 1 pin is " + chPin + ".", List.of(
                    f("CEN", 0, 1, "Counter enable"), f("UIE", 1, 1, "Update (overflow) interrupt enable"),
                    f("CC1IE", 2, 1, "Compare/capture 1 interrupt enable"),
                    f("PWM1EN", 3, 1, "PWM on " + chPin + ": HIGH while CNT < CCR1 (pin must be an output)"),
                    f("IC1EN", 5, 1, "Input capture on " + chPin + ": copy CNT to CCR1 on an edge"),
                    f("ICPOL", 6, 1, "Capture edge: 0 rising, 1 falling")), per));
            r.add(new RegisterDef(per + "_PSC", b + 4, Access.RW, 0, "Prescaler: counter clock = f_clk / (PSC + 1).",
                    List.of(f("PSC", 0, 16, "Prescaler value")), per));
            r.add(new RegisterDef(per + "_ARR", b + 8, Access.RW, 0xFFFF, "Auto-reload: CNT counts 0..ARR, then overflows (period = ARR + 1 ticks).",
                    List.of(f("ARR", 0, 16, "Auto-reload value")), per));
            r.add(new RegisterDef(per + "_CNT", b + 0x0C, Access.RW, 0, "Counter value (16-bit, counts up).",
                    List.of(f("CNT", 0, 16, "Current count")), per));
            r.add(new RegisterDef(per + "_CCR1", b + 0x10, Access.RW, 0, "Compare/capture 1: PWM duty = CCR1 / (ARR + 1).",
                    List.of(f("CCR1", 0, 17, "Compare value (or captured count)")), per));
            r.add(new RegisterDef(per + "_SR", b + 0x14, Access.W1C, 0, "Status flags (write 1 to clear).", List.of(
                    f("UIF", 0, 1, "Update (overflow) flag"), f("CC1IF", 1, 1, "Compare/capture 1 flag")), per));
        }
        long e = Vmcu.EXTI_BASE;
        r.add(new RegisterDef("EXTI_IMR", e, Access.RW, 0, "Interrupt mask: 1 = line n may raise an interrupt.",
                RegisterDef.perPin("MR", "line {n} enabled"), "EXTI"));
        r.add(new RegisterDef("EXTI_RTSR", e + 4, Access.RW, 0, "Rising-edge trigger select.",
                RegisterDef.perPin("TR", "line {n} rising edge"), "EXTI"));
        r.add(new RegisterDef("EXTI_FTSR", e + 8, Access.RW, 0, "Falling-edge trigger select.",
                RegisterDef.perPin("TR", "line {n} falling edge"), "EXTI"));
        r.add(new RegisterDef("EXTI_PR", e + 0x0C, Access.W1C, 0, "Pending: set by an edge; the ISR must write 1 to clear it.",
                RegisterDef.perPin("PR", "line {n} pending"), "EXTI"));
        List<RegisterDef.Field> sel = new ArrayList<>();
        for (int i = 0; i < 16; i++) sel.add(f("SEL" + i, 2 * i, 2, "line " + i + " source: 0 = PA" + i + ", 1 = PB" + i + ", 2 = PC" + i));
        r.add(new RegisterDef("EXTI_PORTSEL", e + 0x10, Access.RW, 0, "Port select: which port drives each EXTI line (2 bits per line).", sel, "EXTI"));

        long n = Vmcu.NVIC_BASE;
        List<RegisterDef.Field> irqBits = new ArrayList<>();
        for (Irq i : Irq.values()) irqBits.add(f(i.name(), i.number(), 1, i.description));
        r.add(new RegisterDef("NVIC_EN", n, Access.RW, 0, "Interrupt enable: 1 bit per IRQ.", irqBits, "NVIC"));
        r.add(new RegisterDef("NVIC_PEND", n + 0x100, Access.RW, 0, "Pending interrupts (read). Write 1 to trigger an IRQ in software.", irqBits, "NVIC"));
        r.add(new RegisterDef("NVIC_CLRPEND", n + 0x180, Access.WO, 0, "Write 1 to cancel a software-triggered pending IRQ.", irqBits, "NVIC"));
        r.add(new RegisterDef("NVIC_ACTIVE", n + 0x200, Access.RO, 0, "Interrupts whose handler is running (nested = several bits).", irqBits, "NVIC"));
        Irq[] irqs = Irq.values();
        for (int k = 0; k * 4 < irqs.length; k++) {
            List<RegisterDef.Field> pf = new ArrayList<>();
            for (int j = 0; j < 4 && k * 4 + j < irqs.length; j++)
                pf.add(f(irqs[k * 4 + j].name(), 8 * j, 4, "Priority 0 (highest) – 15 (lowest)"));
            r.add(new RegisterDef("NVIC_PRI" + k, n + 0x300 + 4L * k, Access.RW, 0, "Priorities: one byte per IRQ (0 = most urgent).", pf, "NVIC"));
        }

        long ad = Vmcu.ADC_BASE;
        r.add(new RegisterDef("ADC_CTRL", ad, Access.RW, 0, "ADC control. Channels: CH0–CH3 = PA0–PA3, CH4–CH7 = PC0–PC3.", List.of(
                f("EN", 0, 1, "ADC enable"), f("START", 1, 1, "Write 1 to start a conversion (reads 1 while busy)"),
                f("CONT", 2, 1, "Continuous mode: start the next conversion automatically"),
                f("EOCIE", 3, 1, "End-of-conversion interrupt enable"), f("CH", 4, 3, "Channel 0–7"),
                f("VREF", 8, 1, "Reference: 0 = VDD, 1 = internal 2.5 V")), "ADC"));
        r.add(new RegisterDef("ADC_STAT", ad + 4, Access.W1C, 0, "ADC status (write 1 to clear EOC).", List.of(
                f("EOC", 0, 1, "Conversion complete"), f("BUSY", 1, 1, "Conversion in progress")), "ADC"));
        r.add(new RegisterDef("ADC_DATA", ad + 8, Access.RO, 0, "Result: code = floor(Vin / Vref × 4096), 0–4095. Conversion takes 112 cycles.",
                List.of(f("DATA", 0, 12, "12-bit result")), "ADC"));
        long da = Vmcu.DAC_BASE;
        r.add(new RegisterDef("DAC_CTRL", da, Access.RW, 0, "DAC control. Output pin PA4.", List.of(f("EN", 0, 1, "DAC enable (drives PA4)")), "DAC"));
        r.add(new RegisterDef("DAC_DATA", da + 4, Access.RW, 0, "Output = DATA / 1024 × VDD (10-bit).", List.of(f("DATA", 0, 10, "10-bit value")), "DAC"));
        for (int u = 0; u < 2; u++) {
            long ub = Vmcu.UART_BASE[u];
            String per = "UART" + u;
            String pins = "TX " + Vmcu.pinName(Vmcu.UART_TX_PIN[u]) + ", RX " + Vmcu.pinName(Vmcu.UART_RX_PIN[u]);
            r.add(new RegisterDef(per + "_BAUD", ub, Access.RW, 103, "Baud divisor: baud = f_clk / (16 × (BAUD + 1)). 16 MHz, 9600 baud → 103.",
                    List.of(f("BAUD", 0, 16, "Divisor")), per));
            r.add(new RegisterDef(per + "_CTRL", ub + 4, Access.RW, 0, "UART control (" + pins + "). Frames are 8N1.", List.of(
                    f("EN", 0, 1, "UART enable"), f("TXEN", 1, 1, "Transmitter enable (takes over the TX pin)"),
                    f("RXEN", 2, 1, "Receiver enable"), f("RXIE", 3, 1, "Interrupt when a byte is received"),
                    f("TXIE", 4, 1, "Interrupt while the TX FIFO has space")), per));
            r.add(new RegisterDef(per + "_STAT", ub + 8, Access.W1C, 0x3, "UART status (write 1 to clear ORE/FE).", List.of(
                    f("TXE", 0, 1, "TX FIFO has space"), f("TC", 1, 1, "Transmission complete (all bits sent)"),
                    f("RXNE", 2, 1, "Received data available"), f("ORE", 3, 1, "Overrun: RX FIFO was full"),
                    f("FE", 4, 1, "Framing error: stop bit was 0")), per));
            r.add(new RegisterDef(per + "_DATA", ub + 0x0C, Access.RW, 0, "Write: queue a byte to send. Read: next received byte.",
                    List.of(f("DATA", 0, 8, "Byte")), per));
            r.add(new RegisterDef(per + "_FIFO", ub + 0x10, Access.RO, 0, "FIFO levels (16 bytes each).", List.of(
                    f("RXCNT", 0, 5, "Bytes waiting in the RX FIFO"), f("TXCNT", 8, 5, "Bytes waiting in the TX FIFO")), per));
        }

        long s = Vmcu.SYS_BASE;
        r.add(new RegisterDef("SYS_CLK", s, Access.RO, 0, "System clock frequency in Hz.", List.of(f("HZ", 0, 32, "Clock in Hz")), "SYS"));
        r.add(new RegisterDef("SYS_CYCLES", s + 4, Access.RO, 0, "Cycle counter, low 32 bits.", List.of(f("CYC", 0, 32, "Cycles")), "SYS"));
        r.add(new RegisterDef("SYS_CYCLESH", s + 8, Access.RO, 0, "Cycle counter, high 32 bits.", List.of(f("CYCH", 0, 32, "Cycles >> 32")), "SYS"));
        r.add(new RegisterDef("SYS_IOV", s + 0x0C, Access.RO, 0, "I/O voltage in millivolts (3300 or 5000).", List.of(f("MV", 0, 16, "mV")), "SYS"));
        r.add(new RegisterDef("SYS_PRIMASK", s + 0x10, Access.RW, 0, "Bit 0 = 1 disables all interrupts (like __disable_irq()).",
                List.of(f("PM", 0, 1, "Interrupts masked")), "SYS"));

        ALL = Collections.unmodifiableList(r);
        for (RegisterDef d : ALL) { BY_NAME.put(d.name(), d); BY_ADDR.put(d.address(), d); }
    }

    public static List<RegisterDef> all() { return ALL; }
    public static RegisterDef byName(String name) { return BY_NAME.get(name); }
    public static RegisterDef byAddress(long address) { return BY_ADDR.get(address); }

    /** Text of {@code vmcu.h}: register macros, bit masks, pin numbers, IRQ numbers and HAL constants. */
    public static String header() {
        StringBuilder b = new StringBuilder();
        b.append("/* vmcu.h — EmbedLab VMCU (virtual teaching microcontroller, not a real chip). Generated. */\n");
        b.append("#ifndef VMCU_H\n#define VMCU_H\n#include <stdint.h>\n#include <stdbool.h>\n\n");
        for (RegisterDef d : ALL) {
            b.append(String.format("#define %-16s (*(volatile uint32_t *)0x%08XUL)   /* %s */%n", d.name(), d.address(), d.description()));
        }
        b.append("\n/* timer CTRL bits */\n");
        b.append("#define TIM_CTRL_CEN    (1u << 0)\n#define TIM_CTRL_UIE    (1u << 1)\n#define TIM_CTRL_CC1IE  (1u << 2)\n");
        b.append("#define TIM_CTRL_PWM1EN (1u << 3)\n#define TIM_CTRL_IC1EN  (1u << 5)\n#define TIM_CTRL_ICPOL  (1u << 6)\n");
        b.append("#define TIM_SR_UIF      (1u << 0)\n#define TIM_SR_CC1IF    (1u << 1)\n");
        b.append("\n/* ADC / DAC / UART bits */\n");
        b.append("#define ADC_CTRL_EN     (1u << 0)\n#define ADC_CTRL_START  (1u << 1)\n#define ADC_CTRL_CONT   (1u << 2)\n");
        b.append("#define ADC_CTRL_EOCIE  (1u << 3)\n#define ADC_CTRL_CH(n)  ((uint32_t)(n) << 4)\n#define ADC_CTRL_VREF   (1u << 8)\n");
        b.append("#define ADC_STAT_EOC    (1u << 0)\n#define DAC_CTRL_EN     (1u << 0)\n");
        b.append("#define UART_CTRL_EN    (1u << 0)\n#define UART_CTRL_TXEN  (1u << 1)\n#define UART_CTRL_RXEN  (1u << 2)\n");
        b.append("#define UART_CTRL_RXIE  (1u << 3)\n#define UART_CTRL_TXIE  (1u << 4)\n");
        b.append("#define UART_STAT_TXE   (1u << 0)\n#define UART_STAT_TC    (1u << 1)\n#define UART_STAT_RXNE  (1u << 2)\n");
        b.append("#define UART_STAT_ORE   (1u << 3)\n#define UART_STAT_FE    (1u << 4)\n");
        b.append("\n/* IRQ numbers (bit positions in NVIC_EN) */\n");
        for (Irq i : Irq.values()) b.append(String.format("#define %-14s %d%n", i.name() + "_IRQn", i.number()));
        b.append("\n/* pin numbers for the HAL layer: PA0..PA15 = 0..15, PB0..PB15 = 16..31, PC0..PC15 = 32..47 */\n");
        for (int p = 0; p < Vmcu.PINS; p++) b.append(String.format("#define %-5s %d%n", Vmcu.pinName(p), p));
        b.append("#define LED_BUILTIN PA5\n");
        b.append("/* analog inputs (ADC channels) */\n#define A0 PA0\n#define A1 PA1\n#define A2 PA2\n#define A3 PA3\n");
        b.append("#define A4 PC0\n#define A5 PC1\n#define A6 PC2\n#define A7 PC3\n#define DAC0 PA4\n");
        b.append("#define HIGH 1\n#define LOW 0\n#define INPUT 0\n#define OUTPUT 1\n#define INPUT_PULLUP 2\n#define INPUT_PULLDOWN 3\n");
        b.append("#define RISING 1\n#define FALLING 2\n#define CHANGE 3\n");
        b.append("#endif\n");
        return b.toString();
    }
}
