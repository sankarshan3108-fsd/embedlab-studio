## The equation

```formula
CPU time = Instruction count × CPI × Clock period
         = Instruction count × CPI / f_clk
```

* **Instruction count** depends on the program, compiler and ISA.
* **CPI** (cycles per instruction) depends on the micro-architecture (pipelining, stalls).
* **Clock rate** depends on technology and design.

A machine with a lower instruction count but higher CPI is not automatically faster — compare **time**.

You can measure all three in EmbedLab: the ISA boards report dynamic instruction count, cycles, CPI and
execution time at the chosen clock in their statistics panel, and **Compare Runs** lets you put two runs side by side.
