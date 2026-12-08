## The basic gates

| A | B | AND | OR | NAND | NOR | XOR | XNOR |
|---|---|---|---|---|---|---|---|
| 0 | 0 | 0 | 0 | 1 | 1 | 0 | 1 |
| 0 | 1 | 0 | 1 | 1 | 0 | 1 | 0 |
| 1 | 0 | 0 | 1 | 1 | 0 | 1 | 0 |
| 1 | 1 | 1 | 1 | 0 | 0 | 0 | 1 |

## Useful identities

```formula
A + 0 = A        A · 1 = A
A + A' = 1       A · A' = 0
A + AB = A       (absorption)
(A·B)' = A' + B'   (A + B)' = A'·B'   (De Morgan)
```

## Gates in software

In Embedded C the same operations are the **bitwise operators**: `&` (AND), `|` (OR), `^` (XOR), `~` (NOT).
`PORT |= mask` is an OR, `PORT &= ~mask` is an AND with NOT — exactly the gate logic applied to 8, 16 or 32 bits at once.
