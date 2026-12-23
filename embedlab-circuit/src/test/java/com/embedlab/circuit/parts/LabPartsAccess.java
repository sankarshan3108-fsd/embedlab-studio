package com.embedlab.circuit.parts;

/** Test access to the package-private BMP280 compensation maths. */
public final class LabPartsAccess {
    private LabPartsAccess() {}

    public static long bmpRawTemp(double t) { return LabParts.Bmp280.rawTemp(t); }
    public static double bmpTemp(long raw) { return LabParts.Bmp280.tempFromRaw(raw); }
    public static long bmpRawPress(double pa, long rawT) { return LabParts.Bmp280.rawPress(pa, LabParts.Bmp280.tFine(rawT)); }
    public static double bmpPress(long rawP, long rawT) { return LabParts.Bmp280.pressFromRaw(rawP, LabParts.Bmp280.tFine(rawT)); }
}
