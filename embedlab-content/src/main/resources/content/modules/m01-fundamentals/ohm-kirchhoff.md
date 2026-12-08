## Ohm's law

For a linear resistor the current is proportional to the voltage across it:

```formula
V = I × R
```

| Quantity | Symbol | Unit |
|---|---|---|
| Voltage | V | volt (V) |
| Current | I | ampere (A) |
| Resistance | R | ohm (Ω) |

## Kirchhoff's current law (KCL)

Charge is conserved, so the **sum of currents entering a node equals the sum leaving it**:
`Σ I_in = Σ I_out`.

## Kirchhoff's voltage law (KVL)

Energy is conserved, so the **sum of voltage rises and drops around any closed loop is zero**:
`Σ V = 0`.

## Power

A resistor converts electrical energy into heat: `P = V·I = I²·R = V²/R`.
Choose a resistor rated at least **2×** the calculated power (e.g. 0.06 W → a ¼ W part is fine).

## Why it matters in embedded systems

* Sizing LED and base resistors (Ohm + KVL).
* Checking that a GPIO pin's total current stays inside the datasheet limit (KCL).
* Estimating battery life from total current (KCL + power).
