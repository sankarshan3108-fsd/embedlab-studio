#include <lpc214x.h>
void delay_ms(unsigned int count) {
    for (unsigned int i = 0; i < count * 3000; i++);
}
int main(void) {
    PINSEL0 &= ~(0xFF << 16);   // Select GPIO function for P0.8 - P0.11
    IODIR0  |=  (0x0F << 8);    // Set P0.8 - P0.11 as outputs
    while (1) {
        for (int bit = 8; bit <= 11; bit++) {
            IOSET0 = (1 << bit);
            delay_ms(250);
            IOCLR0 = (1 << bit);
        }
    }
}
