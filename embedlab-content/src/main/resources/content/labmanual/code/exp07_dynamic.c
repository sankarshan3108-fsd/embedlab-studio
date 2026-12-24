#include <stdio.h>
#include <stdint.h>
int32_t arm_dot_product(const int32_t *samples, const int32_t *weights, int len) {
    int32_t acc = 0;
    for (int i = 0; i < len; i++) {
        int32_t s = samples[i];
        int32_t w = weights[i];
        __asm__ volatile (
            "MLA %0, %1, %2, %0"
            : "+r" (acc)
            : "r" (s), "r" (w)
        );
    }
    return acc;
}
int main(void) {
    int32_t dynamicSamples[4] = {15, 22, 18, 30};
    int32_t coeffs[4] = {1, 2, 2, 1};
    int32_t filteredOut = arm_dot_product(dynamicSamples, coeffs, 4);
    printf("Filtered MAC Output: %ld\n", (long)filteredOut);
    return 0;
}
