.text
.global _start
_start:
    MSR   CPSR_c, #0x10    @ Switch to User Mode (M[4:0] = 10000)
    MOV   R0, #0x55
    SWI   #0x01            @ Triggers Supervisor Mode (10011), saves CPSR to SPSR_svc
    B     .
swi_handler:
    MRS   R1, SPSR         @ Read saved User CPSR from SPSR_svc
    ADD   R0, R0, #1       @ Execute privileged operation
    MOVS  PC, LR           @ Restore CPSR from SPSR_svc and return to User mode
