## Definition

An **embedded system** is a computer system designed to perform a **dedicated function** inside a larger
product, usually with real-time, cost, size and power constraints. Examples: washing-machine controller,
car ECU, smartwatch, pacemaker, router.

## Characteristics

* **Single-purpose / dedicated** — runs one application (firmware) for its whole life.
* **Real-time** — must respond within deadlines (hard or soft).
* **Resource-constrained** — limited memory, CPU speed, power budget and cost.
* **Reactive** — continuously reacts to sensors and inputs.
* **Reliable and long-lived** — often runs unattended for years; watchdogs and fail-safes are common.
* **Hardware–software co-design** — software is written for specific hardware.

## Embedded vs general-purpose computer

| | Embedded system | General-purpose computer |
|---|---|---|
| Function | Fixed, dedicated | Many applications |
| User programmability | Firmware, rarely changed | User installs software |
| OS | None (bare metal) or RTOS | Desktop OS |
| Resources | KB–MB RAM, MHz clocks | GB RAM, GHz clocks |
| Timing | Deterministic, deadlines | Best-effort |
| Power | mW–W, often battery | Tens–hundreds of W |
