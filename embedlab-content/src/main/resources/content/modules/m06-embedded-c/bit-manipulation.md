## The four operations

```c
REG |=  (1u << n);   // set bit n
REG &= ~(1u << n);   // clear bit n
REG ^=  (1u << n);   // toggle bit n
if (REG & (1u << n)) // test bit n
```

Use the `u` suffix so the shift is done on an **unsigned** int: `1 << 31` on a signed 32-bit int is undefined behaviour in C.

## Macros

```c
#define BIT(n)            (1u << (n))
#define SET_BIT(r, n)     ((r) |=  BIT(n))
#define CLEAR_BIT(r, n)   ((r) &= ~BIT(n))
#define TOGGLE_BIT(r, n)  ((r) ^=  BIT(n))
#define READ_BIT(r, n)    (((r) >> (n)) & 1u)
```

## Read-modify-write

`GPIOA_OUT |= BIT(5)` reads the register, ORs the mask and writes it back. If an interrupt modifies the same
register between the read and the write, its change is lost — disable interrupts around the update or use a
set/reset register if the hardware has one.
