<!-- topic -->
```json
{
  "id": "timers-pwm",
  "title": "Timers, Counters and PWM",
  "summary": "Hardware timers measure and generate time: prescalers, reload values, overflow interrupts, input capture and pulse-width modulation.",
  "tags": ["peripheral:TIM", "register:TIM0_CTRL", "register:TIM0_ARR", "register:TIM0_CCR1", "formula:timer", "formula:pwm"],
  "objectives": [
    "Calculate prescaler and reload values for a period.",
    "Configure an 8051 timer delay and a VMCU timer interrupt.",
    "Generate PWM and calculate frequency and duty cycle.",
    "Measure a pulse with input capture."
  ],
  "keyPoints": [
    "A timer is a counter clocked by f_clk / prescaler; it overflows after ARR + 1 ticks.",
    "8051 mode 1: 16-bit, counts up from the loaded value to FFFFH; delay = (65536 − TH:TL) × 12 / f_osc.",
    "PWM: output HIGH while CNT < CCR1 → duty = CCR1 / (ARR + 1), f = f_clk / ((PSC+1)(ARR+1)).",
    "Input capture copies the counter at an edge — precise pulse measurement without polling.",
    "analogWrite() on the VMCU sets up ≈ 1 kHz PWM with 256 steps on PA6, PA7, PB0, PB1."
  ],
  "formulas": [
    {"name": "Timer period", "expr": "T = (PSC + 1)·(ARR + 1) / f_clk", "note": "VMCU"},
    {"name": "8051 reload (mode 1)", "expr": "TH:TL = 65536 − t · f_osc / 12", "note": "50 ms at 11.0592 MHz → 4C00H"},
    {"name": "PWM duty", "expr": "D = CCR1 / (ARR + 1)", "note": ""},
    {"name": "PWM average", "expr": "V_avg = D · V_high", "note": ""}
  ],
  "workedExample": {
    "problem": "8051 at 11.0592 MHz: TH0:TL0 for a 10 ms delay in mode 1?",
    "solution": "Counts = 0.010 × 11 059 200 / 12 = 9216. 65536 − 9216 = 56 320 = **DC00H** → TH0 = DCH, TL0 = 00H."
  },
  "examples": [
    {"title": "8051 10 ms delay with Timer 0", "style": "asm8051", "language": "asm8051", "code": "        ORG 0\n        MOV TMOD,#01H     ; Timer 0, mode 1 (16-bit)\nLOOP:   CPL P1.0\n        MOV TH0,#0DCH     ; 65536 - 9216\n        MOV TL0,#00H\n        SETB TR0\n        JNB TF0,$         ; wait for overflow\n        CLR TR0\n        CLR TF0\n        SJMP LOOP\n        END", "explain": "P1.0 toggles every 10 ms (+ a few instruction cycles) — measure it with the oscilloscope."},
    {"title": "VMCU PWM on PA6 with registers", "style": "register", "language": "c", "code": "#include \"vmcu.h\"\nint main(void) {\n    GPIOA_DIR |= 1u << 6;            // PA6 output (TIM0 channel 1)\n    TIM0_PSC = 15;                   // 1 MHz ticks at 16 MHz\n    TIM0_ARR = 999;                  // 1 kHz period\n    TIM0_CCR1 = 250;                 // 25 % duty\n    TIM0_CTRL = TIM_CTRL_CEN | TIM_CTRL_PWM1EN;\n    while (1) { }\n}", "explain": "The oscilloscope's measurements should show f = 1 kHz and duty = 25 %."}
  ],
  "quiz": [
    {"q": "PSC = 15, ARR = 999 at 16 MHz gives a period of…", "options": ["1 µs", "1 ms", "16 ms", "62.5 ns"], "answer": 1, "explain": "16 × 1000 / 16 MHz = 1 ms."},
    {"q": "PWM with CCR1 = 128 and ARR = 255 has a duty of…", "options": ["12.8 %", "25 %", "50 %", "100 %"], "answer": 2, "explain": "128 / 256."},
    {"q": "8051 mode 2 is…", "options": ["13-bit", "16-bit", "8-bit auto-reload", "split"], "answer": 2, "explain": "TL counts, TH holds the reload value — used for baud rates."},
    {"q": "Input capture is used to…", "options": ["generate PWM", "record the counter value at an input edge", "reset the timer", "read the ADC"], "answer": 1, "explain": "Precise pulse-width and period measurement."},
    {"q": "A 50 % PWM from 5 V averages to…", "options": ["0 V", "2.5 V", "5 V", "1.25 V"], "answer": 1, "explain": "D × V."}
  ],
  "viva": [
    {"q": "Why use a hardware timer instead of a delay loop?", "a": "It is exact, independent of code changes and compiler optimisation, and the CPU can do other work or sleep while it counts."},
    {"q": "How does PWM control LED brightness and motor speed?", "a": "Switching faster than the eye or the motor's mechanical time constant makes the average power proportional to the duty cycle."}
  ]
}
```
## A timer is a counter

A timer counts clock ticks. A **prescaler** divides the clock first; when the counter reaches its **reload/top value** it **overflows**, sets a flag and optionally raises an interrupt:

```formula
T = (PSC + 1) · (ARR + 1) / f_clk
```

| | 8051 Timer 0/1 | VMCU TIM0–3 |
|---|---|---|
| Width | 13/16/8 bit (modes 0–3) | 16 bit |
| Clock | f_osc / 12 | f_clk / (PSC + 1) |
| Overflow flag | TF0/TF1 (TCON) | UIF (TIMn_SR) |
| Interrupt | ET0/ET1 in IE | UIE + NVIC |
| PWM | no (software) | CCR1, PWM1EN |
| Capture | GATE + INTx | IC1EN, CCR1 |

## 8051 timer modes

| Mode | Function |
|---|---|
| 0 | 13-bit timer |
| 1 | 16-bit timer: load TH:TL, wait for TF |
| 2 | 8-bit auto-reload: TL counts, TH reloads it — perfect for baud rates |
| 3 | Timer 0 split into two 8-bit timers |

Timer delays are exact to the machine cycle in EmbedLab's 8051.

## PWM

In PWM mode the output is HIGH while the counter is below the compare value:

```formula
f_PWM = f_clk / ((PSC+1)(ARR+1)),     D = CCR1 / (ARR + 1)
```

Uses: LED dimming, motor speed (through a driver), servo pulses (20 ms period, 1–2 ms HIGH), DAC substitute (with an RC filter), buzzer tones (`tone()`).

## Input capture

When an edge arrives on the channel pin, the hardware copies the counter into CCR1. Subtracting two captures gives a period or pulse width with timer resolution, without polling — the better alternative to `pulseIn()` for an HC-SR04.

<!-- topic -->
```json
{
  "id": "adc-dac-peripheral",
  "title": "Using the ADC and DAC Peripherals",
  "summary": "Configuring the VMCU's 12-bit ADC by registers and with analogRead(), choosing the reference, continuous conversions and the DAC.",
  "tags": ["peripheral:ADC", "peripheral:DAC", "register:ADC_CTRL", "register:ADC_DATA", "register:DAC_DATA"],
  "objectives": [
    "Start a conversion by register and wait for EOC.",
    "Select channels and the reference voltage.",
    "Use the end-of-conversion interrupt or DMA for continuous sampling.",
    "Output an analog voltage with the DAC."
  ],
  "keyPoints": [
    "VMCU ADC: 12 bit, channels CH0–CH3 = PA0–PA3, CH4–CH7 = PC0–PC3; 112 CPU cycles per conversion.",
    "Sequence: select CH in ADC_CTRL, set START, wait for EOC in ADC_STAT, read ADC_DATA, clear EOC.",
    "VREF bit: 0 = VDD (3.3/5 V), 1 = internal 2.5 V (better resolution for small signals).",
    "analogRead(A0) does exactly these register steps.",
    "DAC on PA4: 10 bit, Vout = DATA / 1024 × VDD."
  ],
  "formulas": [
    {"name": "Code", "expr": "code = ⌊Vin / Vref · 4096⌋", "note": "VMCU, 12 bit"},
    {"name": "Conversion time", "expr": "t = 112 / f_clk", "note": "7 µs at 16 MHz"},
    {"name": "DAC", "expr": "Vout = DATA / 1024 · VDD", "note": "PA4"}
  ],
  "workedExample": {
    "problem": "The VMCU runs at 16 MHz. What is the maximum conversion rate, and how many conversions fit in 1 ms?",
    "solution": "t = 112 / 16 MHz = 7 µs → about **142 000 conversions/s**, i.e. **142** per ms (if nothing else slows the loop)."
  },
  "examples": [
    {"title": "ADC by registers", "style": "register", "language": "c", "code": "#include \"vmcu.h\"\nvolatile uint32_t result;\nint main(void) {\n    while (1) {\n        ADC_STAT = ADC_STAT_EOC;                         // clear old flag\n        ADC_CTRL = ADC_CTRL_EN | ADC_CTRL_START | ADC_CTRL_CH(1);\n        while ((ADC_STAT & ADC_STAT_EOC) == 0) { }       // 112 cycles\n        result = ADC_DATA;                               // 0..4095 from PA1\n    }\n}", "explain": "Put a potentiometer on PA1 and watch `result` in the debugger's variables while paused."},
    {"title": "Triangle wave on the DAC", "style": "register", "language": "c", "code": "#include \"vmcu.h\"\nint main(void) {\n    DAC_CTRL = DAC_CTRL_EN;\n    int v = 0, step = 8;\n    while (1) {\n        DAC_DATA = v;\n        v += step;\n        if (v >= 1023 || v <= 0) step = -step;\n    }\n}", "explain": "Probe PA4 with the oscilloscope."}
  ],
  "quiz": [
    {"q": "Which register tells you the conversion is finished?", "options": ["ADC_CTRL", "ADC_STAT (EOC)", "ADC_DATA", "NVIC_EN"], "answer": 1, "explain": "End Of Conversion flag."},
    {"q": "Channel CH5 of the VMCU ADC is pin…", "options": ["PA5", "PC1", "PB5", "PC5"], "answer": 1, "explain": "CH4–CH7 = PC0–PC3."},
    {"q": "Using the 2.5 V internal reference with a 0–1 V sensor…", "options": ["reduces resolution", "improves resolution per volt", "damages the ADC", "is not allowed"], "answer": 1, "explain": "Smaller full scale → smaller LSB (0.61 mV)."},
    {"q": "DAC_DATA = 512 with VDD = 3.3 V gives…", "options": ["0.4 V", "1.65 V", "3.3 V", "0.5 V"], "answer": 1, "explain": "512 / 1024 × 3.3."},
    {"q": "For continuous sampling without CPU load use…", "options": ["delay()", "the EOC interrupt or DMA", "printf", "the watchdog"], "answer": 1, "explain": "DMA can move each result to memory."}
  ],
  "viva": [
    {"q": "Why clear EOC before starting a new conversion?", "a": "EOC stays set from the previous conversion; if it is not cleared, the wait loop would exit immediately with an old result."},
    {"q": "What limits the ADC sampling rate in a program?", "a": "The conversion time plus the code that starts, waits, reads and stores each sample; interrupts or DMA remove the CPU part."}
  ]
}
```
## The VMCU ADC

| Register | Bits |
|---|---|
| ADC_CTRL | EN (0), START (1), CONT (2), EOCIE (3), CH (4–6), VREF (8) |
| ADC_STAT | EOC (0, write 1 to clear), BUSY (1) |
| ADC_DATA | 12-bit result |

A conversion takes **112 CPU cycles**: the input is sampled when START is written.

## Polling sequence

1. Clear EOC (write 1).
2. Write EN | START | CH(n) to ADC_CTRL.
3. Wait until EOC = 1.
4. Read ADC_DATA.

`analogRead()` performs exactly these steps (look at the HAL explanation on the Code tab).

## Interrupts and DMA

With **EOCIE** set and the ADC IRQ enabled, the ADC interrupts after each conversion. With **CONT** it restarts automatically. For high rates, a **DMA** channel triggered by the ADC copies each result into an array while the CPU does something else (see *DMA and watchdog*).

## The reference

The result is relative to the reference: with VREF = VDD a 3.3 V supply gives 0.806 mV per LSB; the internal 2.5 V reference gives 0.61 mV per LSB and is independent of supply variation — better for sensors with small outputs.

## The DAC

The 10-bit DAC drives PA4 with `DATA / 1024 × VDD` through about 100 Ω. `analogWrite(PA4, value)` uses it (0–255 scaled to 10 bits); other pins get PWM instead.

<!-- topic -->
```json
{
  "id": "uart-serial",
  "title": "UART Serial Communication",
  "summary": "Asynchronous serial frames, baud rates and their error, configuring the VMCU and 8051 UARTs, and why the Serial Monitor shows garbage at the wrong speed.",
  "tags": ["peripheral:UART", "register:UART0_BAUD", "register:SCON", "concept:baud", "formula:uart"],
  "objectives": [
    "Draw an 8N1 frame and calculate the time per byte.",
    "Calculate baud divisors and the resulting error.",
    "Configure the 8051 serial port with Timer 1.",
    "Diagnose baud mismatch and wiring errors (TX↔RX)."
  ],
  "keyPoints": [
    "Idle HIGH, start bit LOW, 8 data bits LSB first, stop bit HIGH: 10 bits per byte (8N1).",
    "Both ends must use the same baud within about ±2 % — there is no clock line.",
    "VMCU: baud = f_clk / (16 × (BAUD + 1)); 8051 mode 1: baud = 2^SMOD / 32 × f_osc / (12 × (256 − TH1)).",
    "Cross the wires: TX → RX and RX → TX, and connect the grounds.",
    "11.0592 MHz crystals give exact standard baud rates on the 8051 (TH1 = FDH → 9600)."
  ],
  "formulas": [
    {"name": "Byte time", "expr": "t = 10 / baud", "note": "8N1; 9600 → 1.04 ms"},
    {"name": "VMCU divisor", "expr": "BAUD = round(f / (16 · baud)) − 1", "note": ""},
    {"name": "8051 TH1", "expr": "TH1 = 256 − f_osc / (384 · baud)", "note": "SMOD = 0"},
    {"name": "Baud error", "expr": "e = (actual − wanted) / wanted", "note": "keep |e| < 2 %"}
  ],
  "workedExample": {
    "problem": "The VMCU runs at 16 MHz. Which divisor gives 115 200 baud and what is the error?",
    "solution": "16 000 000 / (16 × 115 200) = 8.68 → BAUD = round(8.68) − 1 = **8** → actual = 16 MHz / (16 × 9) = 111 111 baud, error **−3.5 %**. That is too much for reliable reception, so EmbedLab warns. 9600 baud gives 103 → 9615 baud, +0.16 %."
  },
  "examples": [
    {"title": "8051 sends 'A' at 9600 baud", "style": "asm8051", "language": "asm8051", "code": "        ORG 0\n        MOV TMOD,#20H     ; Timer 1 mode 2 (auto-reload)\n        MOV TH1,#0FDH     ; 9600 baud at 11.0592 MHz\n        MOV SCON,#50H     ; mode 1, receiver on\n        SETB TR1\nAGAIN:  MOV SBUF,#'A'\n        JNB TI,$          ; wait until sent\n        CLR TI\n        SJMP AGAIN\n        END", "explain": "Open the Serial Monitor at 9600 baud. Change it to 4800 and the text becomes garbage."},
    {"title": "Echo with Serial", "style": "hal", "language": "c", "code": "#include <Arduino.h>\nvoid setup() { Serial.begin(9600); Serial.println(\"Type something\"); }\nvoid loop() {\n    while (Serial.available()) {\n        char c = Serial.read();\n        Serial.print(c);\n    }\n}", "explain": "Type in the Serial Monitor's input box; the board echoes it back."}
  ],
  "quiz": [
    {"q": "How long does one 8N1 byte take at 9600 baud?", "options": ["104 µs", "833 µs", "1.04 ms", "10 ms"], "answer": 2, "explain": "10 bits / 9600."},
    {"q": "The UART line when idle is…", "options": ["LOW", "HIGH", "floating", "toggling"], "answer": 1, "explain": "The start bit is the first LOW."},
    {"q": "Bits are sent…", "options": ["MSB first", "LSB first", "in parity order", "randomly"], "answer": 1, "explain": "Standard UART: LSB first."},
    {"q": "With TH1 = FDH, SMOD = 0, 11.0592 MHz the baud rate is…", "options": ["4800", "9600", "19200", "115200"], "answer": 1, "explain": "11 059 200 / (384 × 3) = 9600."},
    {"q": "The Serial Monitor shows random symbols. Most likely…", "options": ["the board is broken", "the baud rates differ", "the TX pin is too strong", "the text is too long"], "answer": 1, "explain": "Each bit is sampled at the wrong time."}
  ],
  "viva": [
    {"q": "Why is UART called asynchronous?", "a": "There is no clock wire; each receiver re-synchronises on the falling edge of every start bit and samples in the middle of each bit using its own clock."},
    {"q": "What is a framing error?", "a": "The receiver found the stop bit LOW where it expected HIGH — usually a baud mismatch or a break condition."}
  ]
}
```
## The frame

```
idle  start  D0 D1 D2 D3 D4 D5 D6 D7  stop  idle
 1      0    LSB  first …          MSB   1     1
```

**8N1**: 8 data bits, no parity, 1 stop bit → 10 bit times per byte. At 9600 baud a byte takes 1.04 ms; at 115 200 baud 87 µs.

## Matching baud rates

There is no clock wire. The receiver waits for the start bit's falling edge, then samples each bit in its middle using its own clock. By the stop bit a mismatch has accumulated over 9.5 bits, so the two clocks must agree within about **±2 %**. Mismatched rates produce garbage — EmbedLab's Serial Monitor shows exactly the bytes a real terminal would.

| | VMCU UART | 8051 serial port |
|---|---|---|
| Baud | f / (16 · (BAUD + 1)) | Timer 1 mode 2 overflow / 32 (×2 with SMOD) |
| Enable | UARTn_CTRL = EN, TXEN, RXEN | SCON = 50H, TR1 = 1 |
| Send | write UARTn_DATA (16-byte FIFO) | write SBUF, wait for TI |
| Receive | RXNE, read UARTn_DATA | RI, read SBUF |
| Pins | UART0 PA9/PA10, UART1 PB6/PB7 | P3.1 TXD, P3.0 RXD |

## Wiring

Cross TX and RX between devices and connect the grounds. A 5 V device's TX into a 3.3 V pin needs a divider unless the pin is 5 V tolerant. RS-232 uses ±12 V and inverted levels: it needs a MAX232; RS-485 uses a differential transceiver for long distances.

## Debugging serial links

1. Same baud and format on both ends?
2. TX ↔ RX crossed, grounds connected?
3. Is the logic analyzer's UART decoder showing the expected bytes on TX?

## Comparison of serial interfaces

<!-- table:serial-buses -->


<!-- topic -->
```json
{
  "id": "spi-bus",
  "title": "SPI: Serial Peripheral Interface",
  "summary": "The fast four-wire synchronous bus: master and slaves, chip select, clock polarity and phase (modes 0–3), and daisy chains.",
  "tags": ["peripheral:SPI0", "register:SPI0_CTRL", "concept:spi", "component:MCP3008"],
  "objectives": [
    "Name the SPI signals and their directions.",
    "Explain CPOL/CPHA and choose the mode from a datasheet.",
    "Read an SPI ADC (MCP3008) byte by byte.",
    "Connect several slaves with separate chip selects."
  ],
  "keyPoints": [
    "Signals: SCLK and MOSI from the master, MISO from the slave, CS (active LOW) per slave.",
    "Full duplex: every clocked-out byte clocks a byte in at the same time.",
    "Mode = CPOL·2 + CPHA; mode 0 (idle LOW, sample on rising) is the most common.",
    "No addresses: one CS line per slave (or a daisy chain such as 74HC595s).",
    "Fast (MHz), but short distances only and no acknowledgement."
  ],
  "formulas": [
    {"name": "Transfer time", "expr": "t = 8 · n_bytes / f_SCK", "note": ""},
    {"name": "VMCU SCK", "expr": "f_SCK = f_clk / 2^(DIV+1)", "note": "SPI0_CTRL.DIV"}
  ],
  "workedExample": {
    "problem": "An MCP3008 conversion needs 3 bytes. How long at 1 MHz SCK, and what is the maximum sample rate?",
    "solution": "24 bits / 1 MHz = **24 µs** per conversion (plus CS handling) → at most about **41 000 samples/s**."
  },
  "examples": [
    {"title": "Read MCP3008 channel 0", "style": "hal", "language": "c", "code": "#include <Arduino.h>\n#include <SPI.h>\n#define CS PB10\nint readAdc(int ch) {\n    digitalWrite(CS, LOW);\n    SPI.transfer(0x01);                          // start bit\n    int hi = SPI.transfer(0x80 | (ch << 4));     // single-ended, channel\n    int lo = SPI.transfer(0x00);\n    digitalWrite(CS, HIGH);\n    return ((hi & 3) << 8) | lo;\n}\nvoid setup() {\n    Serial.begin(9600);\n    pinMode(CS, OUTPUT);\n    digitalWrite(CS, HIGH);\n    SPI.begin();\n}\nvoid loop() { Serial.println(readAdc(0)); delay(200); }", "explain": "Wire SCK PB13 → CLK, MOSI PB15 → DIN, MISO PB14 → DOUT, PB10 → CS. Decode the bytes on the logic analyzer with the SPI decoder."}
  ],
  "quiz": [
    {"q": "Which line carries data from slave to master?", "options": ["MOSI", "MISO", "SCLK", "CS"], "answer": 1, "explain": "Master In, Slave Out."},
    {"q": "SPI mode 0 samples data on…", "options": ["the falling edge, idle high", "the rising edge, idle low", "both edges", "CS edges"], "answer": 1, "explain": "CPOL = 0, CPHA = 0."},
    {"q": "Three SPI slaves usually need how many CS lines?", "options": ["1", "2", "3", "0"], "answer": 2, "explain": "One each (unless daisy-chained)."},
    {"q": "SPI.transfer() returns…", "options": ["nothing", "the byte received while sending", "the status register", "an ACK"], "answer": 1, "explain": "Full duplex."},
    {"q": "Compared with I2C, SPI is…", "options": ["slower, two wires", "faster, more wires, no addresses", "the same", "only for displays"], "answer": 1, "explain": "Typical SPI: several MHz."}
  ],
  "viva": [
    {"q": "How does a master read from a slave if it must send to receive?", "a": "It sends dummy bytes (often 0x00 or 0xFF); the clock pulses they generate shift the slave's data in on MISO."},
    {"q": "What goes wrong if two slaves have CS low at the same time?", "a": "Both drive MISO, the data collides (bus contention) and the master reads garbage."}
  ]
}
```
## Four wires

| Signal | Direction | Function |
|---|---|---|
| SCLK | master → slave | clock |
| MOSI | master → slave | data out |
| MISO | slave → master | data in |
| CS (SS) | master → slave | select, active LOW |

The master drives the clock. On each clock pulse one bit goes out on MOSI **and** one comes in on MISO — SPI is full duplex. Slaves ignore the bus unless their CS is LOW and release MISO (high impedance) when not selected.

## Clock modes

| Mode | CPOL (idle) | CPHA | Data sampled on |
|---|---|---|---|
| 0 | LOW | 0 | rising edge |
| 1 | LOW | 1 | falling edge |
| 2 | HIGH | 0 | falling edge |
| 3 | HIGH | 1 | rising edge |

The datasheet's timing diagram tells you the mode; the MCP3008 accepts 0 and 3. The Instruments tab draws all four as timing diagrams.

## On the VMCU

SPI0 uses SCK PB13, MISO PB14, MOSI PB15; chip select is any GPIO under software control. `SPI.begin()`, `SPI.beginTransaction(SPISettings(1000000, MSBFIRST, SPI_MODE0))` and `SPI.transfer(b)` map onto SPI0_CTRL and SPI0_DATA.

## Several devices

Give each slave its own CS, or **daisy-chain** shift registers: the 74HC595's Q7S feeds the next chip's SER, so 16 bits clocked out fill two registers, latched together with one RCLK pulse.

<!-- topic -->
```json
{
  "id": "i2c-bus",
  "title": "I2C: The Two-Wire Bus",
  "summary": "Open-drain SDA and SCL with pull-ups, addresses, START/STOP, ACK/NACK, and reading registers from sensors and EEPROMs.",
  "tags": ["peripheral:I2C0", "register:I2C0_CMD", "concept:i2c", "component:EEPROM_24C02", "component:TMP102", "component:DS1307"],
  "objectives": [
    "Explain why I2C needs pull-up resistors.",
    "Draw a write and a read transaction with START, address, ACK and STOP.",
    "Read a register from a device (write pointer, repeated START, read).",
    "Choose pull-up values and diagnose a NACK."
  ],
  "keyPoints": [
    "Two open-drain lines, SDA and SCL, each pulled up (≈ 4.7 kΩ at 100 kHz): devices only pull LOW.",
    "Each device has a 7-bit address; the first byte is (address << 1) | R/W.",
    "START: SDA falls while SCL is HIGH; STOP: SDA rises while SCL is HIGH; data changes only while SCL is LOW.",
    "The receiver acknowledges each byte by pulling SDA LOW in the 9th clock (ACK); HIGH = NACK.",
    "Register reads: write the register address, repeated START, then read."
  ],
  "formulas": [
    {"name": "Address byte", "expr": "(addr << 1) | R/W", "note": "0x50 write → 0xA0"},
    {"name": "Pull-up (rise time)", "expr": "R ≤ t_r / (0.8473 · C_bus)", "note": "t_r ≤ 1 µs at 100 kHz"},
    {"name": "Byte time", "expr": "≈ 9 / f_SCL", "note": "8 bits + ACK"}
  ],
  "workedExample": {
    "problem": "Write the I2C sequence to read 2 temperature bytes from a TMP102 at 0x48.",
    "solution": "START, 0x90 (0x48 W), ACK, 0x00 (temperature register), ACK, repeated START, 0x91 (0x48 R), ACK, byte 1 (master ACK), byte 2 (master NACK), STOP. Temperature = ((b1 << 4) | (b2 >> 4)) × 0.0625 °C."
  },
  "examples": [
    {"title": "Read a TMP102", "style": "hal", "language": "c", "code": "#include <Arduino.h>\n#include <Wire.h>\nvoid setup() { Serial.begin(9600); Wire.begin(); }\nvoid loop() {\n    Wire.beginTransmission(0x48);\n    Wire.write(0x00);                    // temperature register\n    Wire.endTransmission(false);         // repeated START\n    Wire.requestFrom(0x48, 2);\n    int msb = Wire.read(), lsb = Wire.read();\n    float t = ((msb << 4) | (lsb >> 4)) * 0.0625;\n    Serial.println(t);\n    delay(500);\n}", "explain": "Wire SCL PB8 and SDA PB9 to the TMP102 with 4.7 kΩ pull-ups to 3V3. Change its temperature while running and check the I2C decoder."}
  ],
  "quiz": [
    {"q": "I2C lines need pull-ups because…", "options": ["they are push-pull", "devices can only pull them LOW (open drain)", "of the clock speed", "they are analog"], "answer": 1, "explain": "Released lines float without pull-ups."},
    {"q": "The first byte to write to address 0x3C is…", "options": ["0x3C", "0x78", "0x79", "0x1E"], "answer": 1, "explain": "0x3C << 1 | 0."},
    {"q": "A START condition is…", "options": ["SCL falls while SDA high", "SDA falls while SCL high", "SDA rises while SCL high", "nine clocks"], "answer": 1, "explain": "SDA rising while SCL high is STOP."},
    {"q": "Wire.endTransmission() returning 2 means…", "options": ["success", "address NACK — no device answered", "data NACK", "bus error"], "answer": 1, "explain": "Wrong address or missing device/wiring."},
    {"q": "The master sends NACK after the last byte it reads to…", "options": ["report an error", "tell the slave to stop sending", "reset the bus", "request more"], "answer": 1, "explain": "Then it sends STOP."}
  ],
  "viva": [
    {"q": "How can several devices share SDA without short circuits?", "a": "Open-drain outputs only pull LOW; a HIGH is produced by the pull-up, so two devices driving different levels simply give LOW — no conflict. This also enables clock stretching and arbitration."},
    {"q": "Why does an EEPROM NACK its address right after a write?", "a": "It is busy with the internal write cycle (≈ 5 ms); software polls with the address until it ACKs again (ACK polling)."}
  ]
}
```
## Open drain and pull-ups

I2C uses two wires — **SDA** (data) and **SCL** (clock) — shared by all devices. Outputs are **open drain**: they can pull a line LOW or let go. The **pull-up resistors** make the line HIGH when nobody pulls. EmbedLab's I2C0 warns when SDA or SCL is floating — the most common beginner mistake.

## A transaction

```
START | addr(7) W | ACK | data | ACK | … | STOP
```

- **START**: SDA falls while SCL is HIGH.
- Data bits change only while SCL is LOW and are read while SCL is HIGH, MSB first.
- After each byte the receiver drives the 9th bit: **ACK = LOW**, NACK = HIGH.
- **STOP**: SDA rises while SCL is HIGH.

## Reading a register

Most sensors have internal registers. To read one: write its address (pointer), send a **repeated START** (no STOP), the address with R = 1, then read; the master ACKs every byte except the last.

| Device (EmbedLab) | Address | Notes |
|---|---|---|
| 24C02 EEPROM | 0x50–0x57 | 5 ms write cycle, 8-byte pages |
| TMP102 temperature | 0x48 / 0x49 | 0.0625 °C per LSB |
| DS1307 RTC | 0x68 | BCD time registers |
| PCF8574 I/O expander | 0x20–0x27 | quasi-bidirectional pins |
| SSD1306 OLED | 0x3C / 0x3D | 0x00 commands, 0x40 data |

## Speed and pull-ups

Standard mode 100 kHz, fast mode 400 kHz. The pull-up and the bus capacitance set the rise time; 4.7 kΩ suits short buses at 100 kHz, 2.2 kΩ at 400 kHz. The logic analyzer's I2C decoder labels addresses, data and ACK/NACK.

<!-- topic -->
```json
{
  "id": "can-bus",
  "title": "CAN Bus",
  "summary": "The robust differential bus of cars and machines: dominant and recessive bits, identifiers and arbitration, frames, CRC, ACK and termination.",
  "tags": ["peripheral:CAN0", "component:CAN_XCVR", "concept:can", "concept:arbitration"],
  "objectives": [
    "Explain dominant and recessive levels on CANH/CANL.",
    "Describe non-destructive bitwise arbitration.",
    "Name the fields of a standard data frame.",
    "Wire a two-node CAN bus with transceivers and terminations."
  ],
  "keyPoints": [
    "Differential pair: dominant (logic 0) CANH ≈ 3.5 V, CANL ≈ 1.5 V; recessive (1) both ≈ 2.5 V.",
    "Dominant always wins (wired-AND): the frame with the lowest identifier wins arbitration without being destroyed.",
    "Frame: SOF, 11-bit ID, RTR, IDE, r0, DLC, 0–8 data bytes, CRC-15, ACK, EOF.",
    "Bit stuffing: after five equal bits a complementary bit is inserted for synchronisation.",
    "Every correct receiver ACKs; the bus needs 120 Ω terminations at both ends."
  ],
  "formulas": [
    {"name": "Bit time", "expr": "t_bit = 1 / bitrate", "note": "500 kbit/s → 2 µs"},
    {"name": "Frame length (no stuffing)", "expr": "≈ 47 + 8 · DLC bits", "note": "standard data frame"},
    {"name": "Termination", "expr": "2 × 120 Ω in parallel = 60 Ω", "note": "measure between CANH and CANL"}
  ],
  "workedExample": {
    "problem": "Nodes with IDs 0x100 and 0x0F0 start a frame at the same time. Who wins, and what happens to the loser?",
    "solution": "0x0F0 = 000 1111 0000, 0x100 = 001 0000 0000. At the third ID bit the 0x100 node sends recessive 1 but reads dominant 0, so it stops transmitting and becomes a receiver. **0x0F0 wins**; the loser retries after the frame automatically — no data is lost."
  },
  "examples": [
    {"title": "Send a CAN frame", "style": "hal", "language": "c", "code": "#include <Arduino.h>\n#include <CAN.h>\nvoid setup() {\n    Serial.begin(115200);\n    CAN.begin(500E3);\n}\nvoid loop() {\n    CAN.beginPacket(0x123);\n    CAN.write(analogRead(A0) >> 4);\n    if (!CAN.endPacket()) Serial.println(\"no ACK - is another node on the bus?\");\n    delay(100);\n}", "explain": "Each board needs a CAN transceiver (TX PA12 → TXD, RX PA11 ← RXD), CANH to CANH, CANL to CANL, and 120 Ω at each end."}
  ],
  "quiz": [
    {"q": "On CAN, a dominant bit is logic…", "options": ["1", "0", "either", "Z"], "answer": 1, "explain": "Dominant = 0 overrides recessive = 1."},
    {"q": "Which identifier has the highest priority?", "options": ["0x7FF", "0x400", "0x123", "0x010"], "answer": 3, "explain": "Lowest ID wins arbitration."},
    {"q": "Bit stuffing inserts a bit after…", "options": ["every byte", "five equal bits", "the CRC", "each ACK"], "answer": 1, "explain": "Guarantees edges for resynchronisation."},
    {"q": "A lone CAN node keeps retrying because…", "options": ["the CRC is wrong", "nobody acknowledges its frames", "the ID is too high", "of the terminators"], "answer": 1, "explain": "ACK needs at least one other node."},
    {"q": "CAN bus terminations are…", "options": ["1 kΩ anywhere", "120 Ω at each end", "none", "a capacitor"], "answer": 1, "explain": "Match the cable impedance, suppress reflections."}
  ],
  "viva": [
    {"q": "Why is CAN robust in a car?", "a": "Differential signalling rejects common-mode noise, CRC detects errors, every frame is acknowledged and faulty nodes switch themselves off; arbitration guarantees the highest-priority message always gets through."},
    {"q": "Why is arbitration called non-destructive?", "a": "The winning frame continues unharmed; losers only stop sending and listen, so no bus time is wasted on collisions."}
  ]
}
```
## Physical layer

CAN uses a twisted pair, **CANH** and **CANL**, with a transceiver at every node:

| State | Logic | CANH | CANL | Difference |
|---|---|---|---|---|
| dominant | 0 | ≈ 3.5 V | ≈ 1.5 V | ≈ 2 V |
| recessive | 1 | ≈ 2.5 V | ≈ 2.5 V | 0 V |

If any node drives dominant, the bus is dominant — a **wired-AND**. Both cable ends need **120 Ω** between CANH and CANL. EmbedLab's transceiver model drives the pair electrically, so a missing node or a broken wire really breaks communication.

## The standard data frame

| Field | Bits |
|---|---|
| SOF | 1 (dominant) |
| Identifier | 11 |
| RTR, IDE, r0 | 3 |
| DLC | 4 (0–8 data bytes) |
| Data | 0–64 |
| CRC | 15 + delimiter |
| ACK slot + delimiter | 2 |
| EOF | 7 recessive |

Between SOF and CRC, a **stuff bit** is inserted after five equal bits, so receivers always see edges to resynchronise. Every node that receives the frame correctly drives the **ACK slot** dominant.

## Arbitration

All nodes may start at the same time. Each one compares the bus with what it sends; a node that sends recessive but reads dominant has lost and becomes a receiver. Lower identifiers are therefore higher priority, and the winning frame is never damaged.

## On the VMCU

CAN0 (TX PA12, RX PA11) implements the frame format, stuffing, CRC, ACK, arbitration and a 4-message receive FIFO with an acceptance filter. The arduino-CAN style API: `CAN.begin(500E3)`, `beginPacket(id)`, `write()`, `endPacket()`, `parsePacket()`, `packetId()`, `read()`. The logic analyzer's CAN decoder shows identifiers, data and ACK.

<!-- topic -->
```json
{
  "id": "dma-watchdog",
  "title": "DMA and the Watchdog in Practice",
  "summary": "Moving data without the CPU — memory-to-memory and peripheral-triggered DMA — and designing watchdog refresh so it really detects failures.",
  "tags": ["peripheral:DMA", "peripheral:WDT", "register:DMA_CH0_CTRL", "register:WDT_KEY"],
  "objectives": [
    "Configure a DMA channel for memory-to-memory copying.",
    "Pace DMA transfers from a peripheral (UART TX, ADC).",
    "Explain how and where to refresh a watchdog.",
    "Detect a watchdog reset at start-up."
  ],
  "keyPoints": [
    "A DMA channel copies COUNT units from SRC to DST with optional increments, then sets a completion flag (and IRQ).",
    "Triggers pace transfers to the peripheral: one unit per UART TX space, ADC conversion or SPI byte.",
    "The CPU is free during DMA; check TCIF or use the interrupt to know when it is done.",
    "Refresh the watchdog only when the main loop has proven its work is progressing.",
    "Read the reset cause at start-up to log watchdog resets."
  ],
  "formulas": [
    {"name": "DMA bytes", "expr": "bytes = COUNT × size", "note": "size 1, 2 or 4"},
    {"name": "Watchdog timeout", "expr": "t = (RLR + 1) · 4 · 2^PR / 32 000 s", "note": "VMCU"}
  ],
  "workedExample": {
    "problem": "Choose PR and RLR for a ≈ 500 ms VMCU watchdog.",
    "solution": "With PR = 2 one count = 4 × 4 / 32 000 = 0.5 ms; RLR + 1 = 1000 → **RLR = 999**, timeout exactly 500 ms (RLR ≤ 4095 ✓). `wdt_enable(500)` chooses the same."
  },
  "examples": [
    {"title": "DMA memory copy", "style": "register", "language": "c", "code": "#include \"vmcu.h\"\nuint8_t src[16] = {1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16};\nuint8_t dst[16];\nint main(void) {\n    DMA_CH0_SRC = (uint32_t) src;\n    DMA_CH0_DST = (uint32_t) dst;\n    DMA_CH0_COUNT = 16;\n    DMA_CH0_CTRL = DMA_CTRL_EN | DMA_CTRL_SRCINC | DMA_CTRL_DSTINC;   // bytes, memory-to-memory\n    while ((DMA_STAT & 1) == 0) { }      // wait for TCIF0\n    while (1) { }\n}", "explain": "Look at dst in the Memory dock before and after; the CPU only waits here, but it could do other work."}
  ],
  "quiz": [
    {"q": "DMA stands for…", "options": ["Digital Memory Access", "Direct Memory Access", "Data Management Array", "Dual Mode ADC"], "answer": 1, "explain": "Transfers without the CPU moving each byte."},
    {"q": "To copy an array, SRC and DST should…", "options": ["both stay fixed", "both increment", "only SRC increments", "decrement"], "answer": 1, "explain": "Fixed addresses are for peripheral data registers."},
    {"q": "Sending a buffer over UART with DMA, DST is…", "options": ["the buffer", "UART0_DATA (fixed)", "SRAM", "the stack"], "answer": 1, "explain": "SRC increments through the buffer, DST stays on the data register, trigger = UART TX."},
    {"q": "The safest place to refresh the watchdog is…", "options": ["a 1 ms timer interrupt", "the main loop after checking all tasks ran", "setup()", "every ISR"], "answer": 1, "explain": "A timer ISR keeps running even if main() hangs."},
    {"q": "After a watchdog reset the VMCU's SYS_RSTCAUSE shows…", "options": ["POR", "WDT", "SW", "nothing"], "answer": 1, "explain": "resetCause() returns 2."}
  ],
  "viva": [
    {"q": "When is DMA worth using?", "a": "For large or continuous transfers — ADC sample buffers, UART/SPI streams, display updates — where moving each byte by CPU would waste time or miss deadlines."},
    {"q": "Can a watchdog make things worse?", "a": "Yes, if the timeout is shorter than legitimate long operations (flash writes, start-up) the system resets in a loop; choose the timeout from measured worst-case loop times."}
  ]
}
```
## DMA

A **DMA controller** is a small engine that copies data while the CPU runs other code. The VMCU has two channels:

| Register | Meaning |
|---|---|
| DMA_CHn_SRC / DST | addresses |
| DMA_CHn_COUNT | units to copy (counts down) |
| DMA_CHn_CTRL | EN, TCIE, SRCINC, DSTINC, SIZE, TRIG |
| DMA_STAT | TCIF0/1 complete, TEIF0/1 bus error |

**Triggers** pace transfers to a peripheral: TRIG = 1 moves one byte each time UART0's transmit FIFO has space, TRIG = 2 one ADC result per conversion, TRIG = 3 one SPI byte. Memory-to-memory (TRIG = 0) runs as fast as possible. A bad address stops the channel with TEIF set and a warning in the console.

## Watchdog design

The watchdog (see *Clocks, reset and low power*) only helps if a refresh proves that the system is healthy:

- refresh in **one place**, the main loop;
- check that every task has run (set flags in tasks, refresh only when all are set, then clear them);
- choose the timeout above the longest legitimate loop time;
- at start-up, read `resetCause()` and log watchdog resets so the field failure can be found.
