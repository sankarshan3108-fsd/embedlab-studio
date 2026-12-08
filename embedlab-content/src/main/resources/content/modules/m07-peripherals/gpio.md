## VMCU GPIO registers

| Register | Purpose |
|---|---|
| `GPIOx_DIR` | 1 = output, 0 = input (one bit per pin) |
| `GPIOx_OUT` | output latch |
| `GPIOx_IN` | pin levels (read-only) |
| `GPIOx_PUPD` | 2 bits per pin: 00 none, 01 pull-up, 10 pull-down |

## Floating inputs

An input pin with nothing connected **floats**: it picks up noise and reads random values.
A pull-up (or pull-down) resistor gives it a defined level when the button is open.
