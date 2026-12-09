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
        r.add(new RegisterDef("SYS_RSTCAUSE", s + 0x14, Access.W1C, 1, "Why the MCU last reset (write 1 to clear).", List.of(
                f("POR", 0, 1, "Power-on"), f("WDT", 1, 1, "Watchdog timeout"), f("SW", 2, 1, "Software reset (SYS_SWRESET)")), "SYS"));
        r.add(new RegisterDef("SYS_SWRESET", s + 0x18, Access.WO, 0, "Write 0x5FA to reset the MCU (like NVIC_SystemReset()).",
                List.of(f("KEY", 0, 16, "Key")), "SYS"));
        addBusRegisters(r);

        ALL = Collections.unmodifiableList(r);
        for (RegisterDef d : ALL) { BY_NAME.put(d.name(), d); BY_ADDR.put(d.address(), d); }
    }

    /** SPI0, I2C0, CAN0, DMA and watchdog registers. */
    private static void addBusRegisters(List<RegisterDef> r) {
        long sp = Spi.BASE;
        r.add(new RegisterDef("SPI0_CTRL", sp, Access.RW, 0, "SPI0 master control (SCK PB13, MISO PB14, MOSI PB15; CS = any GPIO).", List.of(
                f("EN", 0, 1, "SPI enable (takes over SCK and MOSI)"), f("CPOL", 2, 1, "Clock idle level"),
                f("CPHA", 3, 1, "0 = sample on the first clock edge, 1 = on the second"), f("LSBFIRST", 4, 1, "Bit order: 1 = LSB first"),
                f("TCIE", 5, 1, "Interrupt when a byte has been exchanged"), f("DIV", 8, 3, "SCK = f_clk / 2^(DIV+1)")), "SPI0"));
        r.add(new RegisterDef("SPI0_STAT", sp + 4, Access.RO, 1, "SPI0 status.", List.of(
                f("TXE", 0, 1, "DATA can be written"), f("BUSY", 1, 1, "A byte is being shifted"), f("RXNE", 2, 1, "Received byte waiting")), "SPI0"));
        r.add(new RegisterDef("SPI0_DATA", sp + 8, Access.RW, 0, "Write: send a byte (8 clocks). Read: the byte received at the same time.",
                List.of(f("DATA", 0, 8, "Byte")), "SPI0"));
        long ic = I2c.BASE;
        r.add(new RegisterDef("I2C0_CTRL", ic, Access.RW, 0, "I2C0 master control (SCL PB8, SDA PB9, open-drain: pull-ups needed).", List.of(
                f("EN", 0, 1, "I2C enable"), f("IE", 1, 1, "Interrupt when a command is done"), f("FAST", 2, 1, "0 = 100 kHz, 1 = 400 kHz")), "I2C0"));
        r.add(new RegisterDef("I2C0_CMD", ic + 4, Access.WO, 0, "Command: 1 START, 2 STOP, 3 WRITE DATA, 4 READ + ACK, 5 READ + NACK.",
                List.of(f("CMD", 0, 3, "Command code")), "I2C0"));
        r.add(new RegisterDef("I2C0_DATA", ic + 8, Access.RW, 0, "Byte to write / byte read. An address byte is (addr << 1) | R/W.",
                List.of(f("DATA", 0, 8, "Byte")), "I2C0"));
        r.add(new RegisterDef("I2C0_STAT", ic + 0xC, Access.W1C, 0, "I2C0 status (write 1 to clear DONE/BUSERR).", List.of(
                f("BUSY", 0, 1, "Command running"), f("ACK", 1, 1, "The slave acknowledged the last byte"),
                f("BUSERR", 3, 1, "Bus not idle-high at START (missing pull-ups?)"), f("DONE", 4, 1, "Command finished")), "I2C0"));
        long cb = Can.BASE;
        r.add(new RegisterDef("CAN0_CTRL", cb, Access.RW, 0, "CAN0 control (TX PA12, RX PA11; use a CAN transceiver).", List.of(
                f("EN", 0, 1, "CAN enable"), f("RXIE", 1, 1, "Interrupt when a message is received"), f("TXIE", 2, 1, "Interrupt when sent")), "CAN0"));
        r.add(new RegisterDef("CAN0_BTR", cb + 4, Access.RW, 0, "Bit time in CPU cycles (16 MHz / 500 kbit/s = 32).", List.of(f("BT", 0, 16, "Cycles per bit")), "CAN0"));
        r.add(new RegisterDef("CAN0_TXID", cb + 8, Access.RW, 0, "Identifier of the frame to send (11 bits; lower = higher priority).", List.of(f("ID", 0, 11, "Identifier")), "CAN0"));
        r.add(new RegisterDef("CAN0_TXDLC", cb + 0xC, Access.RW, 0, "Number of data bytes to send (0–8).", List.of(f("DLC", 0, 4, "Length")), "CAN0"));
        r.add(new RegisterDef("CAN0_TXDATA0", cb + 0x10, Access.RW, 0, "Data bytes 0–3 (byte 0 in bits 0–7).", List.of(f("D", 0, 32, "Bytes")), "CAN0"));
        r.add(new RegisterDef("CAN0_TXDATA1", cb + 0x14, Access.RW, 0, "Data bytes 4–7.", List.of(f("D", 0, 32, "Bytes")), "CAN0"));
        r.add(new RegisterDef("CAN0_TXREQ", cb + 0x18, Access.WO, 0, "Write 1 to send the frame when the bus is free.", List.of(f("REQ", 0, 1, "Request")), "CAN0"));
        r.add(new RegisterDef("CAN0_STAT", cb + 0x1C, Access.W1C, 0, "CAN0 status (write 1 to clear TXOK/ACKERR/ARBLOST/RXOVR).", List.of(
                f("TXBUSY", 0, 1, "Frame waiting or being sent"), f("TXOK", 1, 1, "Frame sent and acknowledged"),
                f("RXPEND", 2, 1, "Message in the RX FIFO"), f("ACKERR", 3, 1, "Nobody acknowledged (retrying)"),
                f("ARBLOST", 4, 1, "Lost arbitration to a lower ID (will retry)"), f("RXOVR", 5, 1, "RX FIFO overflow")), "CAN0"));
        r.add(new RegisterDef("CAN0_RXID", cb + 0x20, Access.RO, 0, "Identifier of the oldest received message.", List.of(f("ID", 0, 11, "Identifier")), "CAN0"));
        r.add(new RegisterDef("CAN0_RXDLC", cb + 0x24, Access.RO, 0, "Its data length.", List.of(f("DLC", 0, 4, "Length")), "CAN0"));
        r.add(new RegisterDef("CAN0_RXDATA0", cb + 0x28, Access.RO, 0, "Its data bytes 0–3.", List.of(f("D", 0, 32, "Bytes")), "CAN0"));
        r.add(new RegisterDef("CAN0_RXDATA1", cb + 0x2C, Access.RO, 0, "Its data bytes 4–7.", List.of(f("D", 0, 32, "Bytes")), "CAN0"));
        r.add(new RegisterDef("CAN0_RXPOP", cb + 0x30, Access.WO, 0, "Write 1 to remove the oldest message (4-message FIFO).", List.of(f("POP", 0, 1, "Pop")), "CAN0"));
        r.add(new RegisterDef("CAN0_FILTER", cb + 0x34, Access.RW, 0, "Accept a message if (id & MASK) == (FILTER & MASK).", List.of(f("ID", 0, 11, "Filter")), "CAN0"));
        r.add(new RegisterDef("CAN0_MASK", cb + 0x38, Access.RW, 0, "Identifier bits that must match (0 = accept everything).", List.of(f("M", 0, 11, "Mask")), "CAN0"));
        long db = Dma.BASE;
        for (int ch = 0; ch < 2; ch++) {
            String per = "DMA_CH" + ch;
            long b0 = db + 0x20L * ch;
            r.add(new RegisterDef(per + "_CTRL", b0, Access.RW, 0, "DMA channel " + ch + " control.", List.of(
                    f("EN", 0, 1, "Start / running"), f("TCIE", 1, 1, "Interrupt on transfer complete"),
                    f("SRCINC", 3, 1, "Increment SRC after each unit"), f("DSTINC", 4, 1, "Increment DST after each unit"),
                    f("SIZE", 5, 2, "0 byte, 1 half-word, 2 word"), f("TRIG", 8, 3, "0 none (memory-to-memory), 1 UART0 TX, 2 ADC, 3 SPI0")), "DMA"));
            r.add(new RegisterDef(per + "_SRC", b0 + 4, Access.RW, 0, "Source address.", List.of(f("ADDR", 0, 32, "Address")), "DMA"));
            r.add(new RegisterDef(per + "_DST", b0 + 8, Access.RW, 0, "Destination address.", List.of(f("ADDR", 0, 32, "Address")), "DMA"));
            r.add(new RegisterDef(per + "_COUNT", b0 + 0xC, Access.RW, 0, "Units left to copy (counts down to 0).", List.of(f("N", 0, 16, "Count")), "DMA"));
        }
        r.add(new RegisterDef("DMA_STAT", db + Dma.STAT, Access.W1C, 0, "DMA flags (write 1 to clear).", List.of(
                f("TCIF0", 0, 1, "Channel 0 complete"), f("TCIF1", 1, 1, "Channel 1 complete"),
                f("TEIF0", 2, 1, "Channel 0 bus error"), f("TEIF1", 3, 1, "Channel 1 bus error")), "DMA"));
        long wb = Wdt.BASE;
        r.add(new RegisterDef("WDT_KEY", wb, Access.WO, 0, "0xCCCC start, 0xAAAA refresh (kick), 0x5555 unlock PR/RLR.", List.of(f("KEY", 0, 16, "Key")), "WDT"));
        r.add(new RegisterDef("WDT_PR", wb + 4, Access.RW, 0, "Prescaler: one count = 4 × 2^PR / 32 kHz (PR 0–6).", List.of(f("PR", 0, 3, "Prescaler")), "WDT"));
        r.add(new RegisterDef("WDT_RLR", wb + 8, Access.RW, 0xFFF, "Reload: timeout = (RLR + 1) counts.", List.of(f("RLR", 0, 12, "Reload")), "WDT"));
        r.add(new RegisterDef("WDT_CNT", wb + 0xC, Access.RO, 0xFFF, "Counts left before the reset.", List.of(f("CNT", 0, 12, "Counter")), "WDT"));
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
        b.append("\n/* SPI / I2C / CAN / DMA / WDT */\n");
        b.append("#define SPI_CTRL_EN     (1u << 0)\n#define SPI_CTRL_CPOL   (1u << 2)\n#define SPI_CTRL_CPHA   (1u << 3)\n");
        b.append("#define SPI_STAT_BUSY   (1u << 1)\n#define SPI_STAT_RXNE   (1u << 2)\n");
        b.append("#define I2C_CMD_START 1\n#define I2C_CMD_STOP 2\n#define I2C_CMD_WRITE 3\n#define I2C_CMD_READ_ACK 4\n#define I2C_CMD_READ_NACK 5\n");
        b.append("#define I2C_STAT_BUSY   (1u << 0)\n#define I2C_STAT_ACK    (1u << 1)\n#define I2C_STAT_DONE   (1u << 4)\n");
        b.append("#define CAN_STAT_TXBUSY (1u << 0)\n#define CAN_STAT_TXOK   (1u << 1)\n#define CAN_STAT_RXPEND (1u << 2)\n");
        b.append("#define DMA_CTRL_EN     (1u << 0)\n#define DMA_CTRL_TCIE   (1u << 1)\n#define DMA_CTRL_SRCINC (1u << 3)\n#define DMA_CTRL_DSTINC (1u << 4)\n");
        b.append("#define WDT_KEY_START   0xCCCC\n#define WDT_KEY_REFRESH 0xAAAA\n#define WDT_KEY_UNLOCK  0x5555\n#define RSTCAUSE_WDT    (1u << 1)\n");
        b.append("/* Arduino SPI constants */\n#define LSBFIRST 0\n#define MSBFIRST 1\n");
        b.append("#define SPI_MODE0 0\n#define SPI_MODE1 1\n#define SPI_MODE2 2\n#define SPI_MODE3 3\n");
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
