package com.embedlab.circuit.parts;

/**
 * Brushed DC motor physics (SI units), used by the DC_MOTOR part:
 * <pre>
 *   electrical:  V = Ra·i + Ke·ω                 (armature inductance neglected: L/Ra is well below 1 ms)
 *   mechanical:  J·dω/dt = Kt·i − B·ω − (Tc + T_load)·sign(ω),   Kt = Ke
 * </pre>
 * The constants come from datasheet-style values: at the rated voltage with no load the motor turns at the no-load
 * speed and draws the no-load current. Half of that no-load friction is Coulomb (a fixed torque — this gives the small
 * starting voltage) and half viscous (∝ speed). Integration is semi-implicit, so it is stable for any time step.
 */
public final class DcMotorPhysics {

    public final double ra, ke, kt, j, b, tc, tLoad;
    /** Angular speed in rad/s (positive = clockwise = current into +). */
    public double w;

    private DcMotorPhysics(double ra, double ke, double j, double b, double tc, double tLoad) {
        this.ra = ra; this.ke = ke; this.kt = ke; this.j = j; this.b = b; this.tc = tc; this.tLoad = tLoad;
    }

    /**
     * @param ratedV  rated voltage (V)          @param noLoadRpm   speed at the rated voltage, no load
     * @param noLoadA no-load current (A)        @param ra          armature resistance (Ω)
     * @param loadNm  extra load torque (N·m)    @param tauM        mechanical time constant (s)
     */
    public static DcMotorPhysics of(double ratedV, double noLoadRpm, double noLoadA, double ra, double loadNm, double tauM) {
        ra = Math.max(0.1, ra);
        double w0 = Math.max(1, noLoadRpm) * 2 * Math.PI / 60;
        double i0 = Math.max(0, Math.min(noLoadA, 0.9 * ratedV / ra));          // back-EMF must stay positive
        double ke = Math.max(1e-6, (ratedV - ra * i0) / w0);
        double friction = ke * i0;                                             // torque lost at no load
        double tc = 0.5 * friction, b = 0.5 * friction / w0;
        double j = Math.max(1e-3, tauM) * ke * ke / ra;                        // τm = J·Ra / (Kt·Ke)
        return new DcMotorPhysics(ra, ke, j, b, tc, Math.max(0, loadNm));
    }

    public double current(double v) { return (v - ke * w) / ra; }

    public double rpm() { return w * 60 / (2 * Math.PI); }

    /** Lowest voltage that overcomes the fixed friction and load torque. */
    public double startingVoltage() { return ra * (tc + tLoad) / kt; }

    /** Final speed for a terminal voltage held constant (rad/s). */
    public double steadySpeed(double v) {
        double drive = kt * v / ra, hold = tc + tLoad;
        if (Math.abs(drive) <= hold) return 0;
        return Math.signum(drive) * (Math.abs(drive) - hold) / (kt * ke / ra + b);
    }

    public boolean settled(double v) { return Math.abs(w - steadySpeed(v)) < 0.1; }

    /** Advances the speed by {@code dt} seconds with the terminal voltage {@code v}. */
    public void advance(double v, double dt) {
        double h = 5e-4;
        int n = (int) Math.ceil(dt / h);
        h = dt / Math.max(1, n);
        for (int k = 0; k < n; k++) step(v, h);
    }

    private void step(double v, double h) {
        double drive = kt * v / ra, hold = tc + tLoad;
        if (Math.abs(w) < 1e-6) {
            if (Math.abs(drive) <= hold) { w = 0; return; }                    // static friction holds the shaft
        }
        double dir = Math.abs(w) >= 1e-6 ? Math.signum(w) : Math.signum(drive);
        double next = (j * w / h + drive - hold * dir) / (j / h + kt * ke / ra + b);
        if (Math.abs(w) >= 1e-6 && Math.signum(next) != Math.signum(w)) next = 0; // friction stops it; it cannot push it backwards
        w = next;
    }
}
