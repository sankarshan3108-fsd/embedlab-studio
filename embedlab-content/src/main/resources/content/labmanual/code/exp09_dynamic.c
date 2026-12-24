#include <stdint.h>
volatile uint32_t irq_event_count = 0;
void __attribute__((interrupt("IRQ"))) EINT0_IRQHandler(void) {
    irq_event_count++;
    *(volatile uint32_t *)0xE01FC140 = 0x01; // Clear EXTINT flag
    *(volatile uint32_t *)0xFFFFF030 = 0x00; // Acknowledge VICVectAddr
}
int main(void) {
    while (1) {
        if (irq_event_count > 0) {
            // Main background loop reacts dynamically to hardware IRQ count
        }
    }
}
