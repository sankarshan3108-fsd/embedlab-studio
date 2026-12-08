## Series resistor

```formula
R = (Vs − Vf) / If
```

Typical Vf: red 1.8–2.0 V, yellow-green (GaP) 2.0–2.2 V, blue/white/true-green (InGaN) 2.8–3.3 V. Indicator LEDs need only 2–10 mA.

## Sourcing vs sinking

* **Sourcing:** GPIO → R → LED → GND. LED is ON when the pin is HIGH.
* **Sinking:** VCC → R → LED → GPIO. LED is ON when the pin is LOW (active-low).

## GPIO limits

MCU pins have a per-pin limit (e.g. 20 mA recommended, 40 mA absolute maximum on an ATmega328P) and a total
package limit. For loads above a few tens of mA use a transistor or MOSFET switch.
