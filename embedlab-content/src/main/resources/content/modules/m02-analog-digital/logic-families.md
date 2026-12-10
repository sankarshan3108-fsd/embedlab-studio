## Input and output thresholds

A digital input does not see "0" and "1" — it sees a **voltage**. Each logic family guarantees:

| Parameter | Meaning | 74 (standard TTL) | 74LS (TTL) | 74HC @ 5 V | 3.3 V MCU (typical CMOS input) |
|---|---|---|---|---|---|
| VIL(max) | highest voltage read as LOW | 0.8 V | 0.8 V | 1.5 V | 0.3·VDD ≈ 0.99 V |
| VIH(min) | lowest voltage read as HIGH | 2.0 V | 2.0 V | 3.5 V | 0.7·VDD ≈ 2.31 V |
| VOL(max) | worst-case LOW output | 0.4 V | 0.5 V | 0.1 V (at 20 µA) | 0.4 V (at a few mA) |
| VOH(min) | worst-case HIGH output | 2.4 V | 2.7 V | 4.4 V (at 20 µA, VCC = 4.5 V) | VDD − 0.4 ≈ 2.9 V |

Test conditions matter: standard 74 TTL figures are at IOL = 16 mA / IOH = −0.4 mA; 74LS VOL(max) = 0.5 V is at
IOL = 8 mA (0.4 V at 4 mA). JEDEC LVTTL/LVCMOS 3.3 V inputs use VIH = 2.0 V and VIL = 0.8 V, while many MCUs
specify 0.7·VDD / 0.3·VDD — always check the datasheet of the actual part.

Between VIL and VIH the input is **undefined** — EmbedLab shows such nets as **X**.

## Noise margins

```formula
NM_H = VOH(min) − VIH(min)
NM_L = VIL(max) − VOL(max)
```

For standard 74 TTL: NM_H = 2.4 − 2.0 = **0.4 V** and NM_L = 0.8 − 0.4 = **0.4 V**.

For 74LS: NM_H = 2.7 − 2.0 = **0.7 V** and NM_L = 0.8 − 0.5 = **0.3 V**.

## Mixing 3.3 V and 5 V

* **3.3 V → 5 V TTL input:** 2.9 V ≥ 2.0 V, so it works directly.
* **3.3 V → 5 V CMOS (74HC) input:** 2.9 V < 3.5 V, so it is *not* guaranteed — use a level shifter (74HCT, BSS138).
* **5 V → 3.3 V input:** usually exceeds the absolute maximum (VDD + 0.3 V) — use a divider or level shifter unless the pin is 5 V-tolerant.

## Logic families compared

<!-- table:logic-families -->
