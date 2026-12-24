#include <lpc214x.h>
int main(void) {
    PINSEL0 = 0x00000000;        // All P0.0 - P0.15 as GPIO
    IODIR0 &= ~(0x0F << 0);      // P0.0 - P0.3 as Inputs (Switches)
    IODIR0 |=  (0x0F << 8);      // P0.8 - P0.11 as Outputs (LEDs)
    while (1) {
        unsigned int sw_state = (~IOPIN0) & 0x0F;
        IOCLR0 = (0x0F << 8);
        IOSET0 = (sw_state << 8);
    }
}
