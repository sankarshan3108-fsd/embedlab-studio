## Tasks and states

A **task** is an independent thread of execution with its own stack. States: **Ready**, **Running**,
**Blocked** (waiting for time, a semaphore, a queue…), **Suspended**.

## Scheduling

* **Round-robin:** equal time slices in turn.
* **Priority preemptive:** the highest-priority ready task always runs; it preempts lower ones immediately.
* **Rate-monotonic (RMS):** static priorities, shorter period = higher priority. Schedulable if
  `U = Σ Ci/Ti ≤ n(2^(1/n) − 1)` (sufficient test).
* **Earliest-deadline-first (EDF):** dynamic priorities; schedulable if `U ≤ 1`.

## Hard vs soft real-time

* **Hard:** missing a deadline is a failure (airbag, ABS).
* **Soft:** missing degrades quality (video frame drop).
