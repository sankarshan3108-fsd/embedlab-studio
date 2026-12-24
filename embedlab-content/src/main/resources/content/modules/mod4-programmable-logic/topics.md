# Module IV — Programmable Logic Design for Embedded Systems

<!-- topic -->
```json
{
 "id": "m4-vhdl",
 "title": "VHDL design: combinational logic and state machines",
 "summary": "Entity and architecture, std_logic, concurrent vs sequential statements, clocked processes, FSMs.",
 "objectives": [
  "Write combinational logic with when/else and with/select",
  "Write a clocked FSM with asynchronous reset"
 ],
 "keyPoints": [
  "entity = interface, architecture = behaviour",
  "std_logic has nine values ('U' 'X' '0' '1' 'Z' …)",
  "Signals update after a delta cycle; variables immediately",
  "Clocked process: if rst = '1' … elsif rising_edge(clk) …",
  "numeric_std: unsigned/signed with + and conversions"
 ],
 "tags": [
  "exp:exp10",
  "exp:exp12"
 ],
 "quiz": [
  {
   "q": "The VHDL unit that declares the ports is the:",
   "options": [
    "Architecture",
    "Entity",
    "Process",
    "Package body"
   ],
   "answer": 1,
   "explain": ""
  },
  {
   "q": "rising_edge(clk) is true when clk:",
   "options": [
    "Is '1'",
    "Changed from '0' to '1'",
    "Changed from '1' to '0'",
    "Is 'Z'"
   ],
   "answer": 1,
   "explain": ""
  },
  {
   "q": "A signal assigned in a process takes its new value:",
   "options": [
    "Immediately",
    "After the process suspends (next delta)",
    "After 1 ns",
    "At the next clock only"
   ],
   "answer": 1,
   "explain": ""
  },
  {
   "q": "To add 1 to a 4-bit counter you declare it as:",
   "options": [
    "std_logic_vector",
    "unsigned (numeric_std)",
    "boolean",
    "bit"
   ],
   "answer": 1,
   "explain": ""
  },
  {
   "q": "In the traffic FSM, lights depends only on the state, so it is a:",
   "options": [
    "Mealy machine",
    "Moore machine",
    "Combinational circuit",
    "Latch"
   ],
   "answer": 1,
   "explain": ""
  }
 ],
 "viva": [
  {
   "q": "What is the difference between a signal and a variable in VHDL?",
   "a": "A variable changes immediately within a process; a signal assignment is scheduled and takes effect one delta cycle later."
  }
 ]
}
```
A VHDL design has an **entity** (the ports, with mode `in`, `out`, `inout` or `buffer` and a type) and an
**architecture** describing its behaviour. Signals of type `std_logic` take nine values — `'0'`, `'1'`, `'Z'`
(high impedance), `'U'` (uninitialised), `'X'` (conflict) and weak variants.

**Concurrent** statements (`y <= a and b;`, `when … else`, `with … select`) describe combinational logic: they
re-evaluate whenever an input changes. A **process** with a sensitivity list contains **sequential** statements
(`if`, `case`). A clocked process models registers:

```vhdl
process(clk, rst) begin
  if rst = '1' then state <= S_RED;            -- asynchronous reset
  elsif rising_edge(clk) then state <= next_state(state); end if;
end process;
```

Signal assignments take effect after a **delta cycle**, which is how VHDL simulates parallel hardware
deterministically. For arithmetic, `ieee.numeric_std` provides `unsigned` and `signed` with `+`, `to_unsigned`,
`to_integer` and conversions to and from `std_logic_vector`.

<!-- topic -->
```json
{
 "id": "m4-lpc-gpio",
 "title": "LPC2148 GPIO and the pin connect block",
 "summary": "Memory-mapped GPIO registers, PINSEL, IODIR, IOSET, IOCLR and IOPIN.",
 "objectives": [
  "Configure LPC2148 pins as inputs and outputs at register level",
  "Read switches and drive LEDs without a HAL"
 ],
 "keyPoints": [
  "PINSEL0/1: two bits per pin, 00 = GPIO",
  "IODIR0 bit = 1 → output",
  "IOSET0/IOCLR0: write 1s to set/clear only those pins",
  "IOPIN0: read the pin levels"
 ],
 "tags": [
  "exp:exp11",
  "exp:exp09"
 ],
 "quiz": [
  {
   "q": "On the LPC2148, IODIR0 bit = 1 makes the pin:",
   "options": [
    "An input",
    "An output",
    "Analog",
    "Open drain"
   ],
   "answer": 1,
   "explain": ""
  },
  {
   "q": "Writing 0x100 to IOCLR0:",
   "options": [
    "Sets P0.8 HIGH",
    "Clears P0.8 to LOW",
    "Makes P0.8 an input",
    "Does nothing"
   ],
   "answer": 1,
   "explain": ""
  },
  {
   "q": "PINSEL0 bits 17:16 = 00 select for P0.8:",
   "options": [
    "UART",
    "GPIO",
    "PWM",
    "ADC"
   ],
   "answer": 1,
   "explain": ""
  },
  {
   "q": "With active-low switches, a pressed switch reads:",
   "options": [
    "1",
    "0",
    "Z",
    "X"
   ],
   "answer": 1,
   "explain": ""
  },
  {
   "q": "IOPIN0 returns:",
   "options": [
    "The output latch only",
    "The current pin levels",
    "The direction bits",
    "The pin functions"
   ],
   "answer": 1,
   "explain": ""
  }
 ],
 "viva": [
  {
   "q": "Why does the LPC2148 provide IOSET and IOCLR instead of only IOPIN?",
   "a": "So individual pins can change without a read-modify-write of the whole port, which could race with interrupts."
  }
 ]
}
```
The LPC2148's peripherals are **memory-mapped**: writing to an address controls hardware. Each pin can have several
functions, chosen in the **pin connect block** (PINSEL0 for P0.0–P0.15, PINSEL1 for P0.16–P0.31, two bits per pin;
00 = GPIO).

| Register | Address | Use |
|---|---|---|
| IOPIN0 | 0xE0028000 | read pin levels |
| IOSET0 | 0xE0028004 | write 1 → pin HIGH |
| IODIR0 | 0xE0028008 | 1 = output |
| IOCLR0 | 0xE002800C | write 1 → pin LOW |

Separate set and clear registers let one pin change without a read-modify-write of the whole port. Active-low
switches read 0 when pressed, so code typically inverts and masks: `(~IOPIN0) & 0x0F`.

<!-- topic -->
```json
{
 "id": "m4-codesign",
 "title": "Hardware–software co-design: FPGA and MCU",
 "summary": "Partitioning work between programmable logic and a microcontroller; parallel bus interfaces.",
 "objectives": [
  "Decide which tasks belong in the FPGA and which in software",
  "Design a simple parallel interface between FPGA and MCU"
 ],
 "keyPoints": [
  "FPGA: fast, parallel, deterministic (counters, filters, protocols)",
  "MCU: flexible control, formatting, communication",
  "Parallel bus + common ground; beware torn reads",
  "Same logic level (3.3 V) on both sides"
 ],
 "tags": [
  "exp:exp12"
 ],
 "quiz": [
  {
   "q": "Which task suits the FPGA best?",
   "options": [
    "Formatting JSON",
    "Counting very fast pulses",
    "Connecting to Wi-Fi",
    "Printing to Serial"
   ],
   "answer": 1,
   "explain": ""
  },
  {
   "q": "Exp 12's 4-bit counter after 16 pulses shows:",
   "options": [
    "16",
    "15",
    "0",
    "1"
   ],
   "answer": 2,
   "explain": "It wraps."
  },
  {
   "q": "ovf_flag in Exp 12 is '1' when cnt is:",
   "options": [
    "0",
    "8",
    "15",
    "16"
   ],
   "answer": 2,
   "explain": ""
  },
  {
   "q": "A torn read happens when the MCU:",
   "options": [
    "Reads the bus while bits are changing",
    "Uses pull-ups",
    "Shares ground",
    "Reads too slowly"
   ],
   "answer": 0,
   "explain": ""
  },
  {
   "q": "FPGA and MCU in Exp 12 must share:",
   "options": [
    "A clock",
    "A ground",
    "A reset button",
    "A program"
   ],
   "answer": 1,
   "explain": ""
  }
 ],
 "viva": [
  {
   "q": "How could the MCU avoid torn reads of the counter?",
   "a": "Use a latch or handshake signal, sample twice and compare, or have the FPGA output Gray code."
  }
 ]
}
```
In **co-design** the system is split: logic that must react to every nanosecond-scale event (pulse counting, PWM
generation, protocol framing) goes into the **FPGA**, while decisions, formatting and networking stay in **software**
on the MCU.

Exp 12 connects a 4-bit counter and an overflow flag to five MCU inputs. The MCU samples them whenever it likes; the
FPGA never misses a pulse. Because the MCU reads the bits one by one, it can catch the bus mid-change (a **torn read**);
real designs add a latch signal, a handshake or Gray-coded counters.
