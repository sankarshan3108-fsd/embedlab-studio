.syntax unified
.global static_offset_copy
@ R0 = Source Address, R1 = Destination Address
static_offset_copy:
    LDR   R2, [R0, #0]     @ Immediate offset 0
    ADD   R2, R2, #10      @ Brightness bias +10
    STR   R2, [R1, #0]
    LDR   R3, [R0, #4]     @ Immediate offset +4 bytes
    ADD   R3, R3, #10
    STR   R3, [R1, #4]
    BX    LR
