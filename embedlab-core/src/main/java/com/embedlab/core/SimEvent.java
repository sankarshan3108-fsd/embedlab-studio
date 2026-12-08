package com.embedlab.core;

/** An entry on the simulation event timeline (interrupt, reset, DMA transfer, peripheral event...). */
public record SimEvent(long timeNs, String source, Kind kind, String message) {
    public enum Kind { INTERRUPT, RESET, DMA, PERIPHERAL, STIMULUS, ERROR, INFO }
}
