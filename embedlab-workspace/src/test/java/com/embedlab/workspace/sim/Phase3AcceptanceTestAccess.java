package com.embedlab.workspace.sim;

import com.embedlab.workspace.model.Practical;

/** Lets other test packages reuse the Phase 3 sample practical. */
public final class Phase3AcceptanceTestAccess {
    public Practical practical() { return new Phase3AcceptanceTest().buildPractical(); }
}
