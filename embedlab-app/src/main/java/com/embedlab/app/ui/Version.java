package com.embedlab.app.ui;

/** Application version, from the jar manifest (Implementation-Version) when packaged. */
public final class Version {
    private Version() {}

    public static final String VERSION = resolve();

    private static String resolve() {
        String v = Version.class.getPackage() == null ? null : Version.class.getPackage().getImplementationVersion();
        return v == null || v.isBlank() ? "2.0.0" : v;
    }
}
