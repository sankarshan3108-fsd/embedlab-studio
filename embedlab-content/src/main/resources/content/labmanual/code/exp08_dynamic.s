.syntax unified
.global dynamic_buffer_scale
@ R0 = src_ptr, R1 = dst_ptr, R2 = element_count, R3 = scale_factor
dynamic_buffer_scale:
    CMP   R2, #0
    BEQ   done
loop_copy:
    LDR   R4, [R0], #4     @ Post-indexed addressing: load *R0, then R0 += 4
    MUL   R4, R4, R3       @ Scale pixel/sample dynamically
    STR   R4, [R1], #4     @ Post-indexed store: store *R1, then R1 += 4
    SUBS  R2, R2, #1       @ Decrement loop counter and update flags
    BNE   loop_copy
done:
    BX    LR
