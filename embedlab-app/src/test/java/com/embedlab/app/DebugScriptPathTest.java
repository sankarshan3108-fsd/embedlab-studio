package com.embedlab.app;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** Screenshots may only be written as plain file names into the fixed screenshot folder. */
class DebugScriptPathTest {

    @Test void plainNamesGoToTheScreenshotFolder() {
        Path p = DebugScript.screenshotTarget("home");
        assertEquals("home.png", p.getFileName().toString());
        assertTrue(p.getParent().endsWith(Path.of("target", "screenshots")), p.toString());
        assertEquals("topic.png", DebugScript.screenshotTarget("topic.png").getFileName().toString());
    }

    @Test void pathsAreRejected() {
        for (String bad : new String[]{"/c/Users/x.png", "C:\\Users\\x.png", "C:x.png", "../x.png", "sub/x.png",
                "sub\\x.png", "", "  "}) {
            assertThrows(IllegalArgumentException.class, () -> DebugScript.screenshotTarget(bad), bad);
        }
    }
}
