package com.orodent.ecos.misurazioni.markings;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.*;

import java.nio.file.*;
import java.util.concurrent.TimeUnit;

@Tag("javafx")
class MarkingSheetUiTest {
    @Test
    void rendersEightRowsOnLandscapeA4AndEveryPrintedBarcodeDecodesToItsOwnDisc() throws Exception {
        String cp =
                System.getProperty(
                                "surefire.test.class.path", System.getProperty("java.class.path"))
                        + java.io.File.pathSeparator
                        + System.getProperty("jdk.module.path", "");
        Path log = Path.of("target/marking-sheet-ui.log");
        var process =
                new ProcessBuilder(
                                Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                                "-cp",
                                cp,
                                MarkingSheetUiProbe.class.getName())
                        .redirectErrorStream(true)
                        .redirectOutput(log.toFile())
                        .start();
        try {
            assertTrue(process.waitFor(75, TimeUnit.SECONDS), "See " + log);
            assertEquals(
                    0,
                    process.exitValue(),
                    () -> {
                        try {
                            return Files.readString(log);
                        } catch (Exception e) {
                            return e.toString();
                        }
                    });
        } finally {
            if (process.isAlive()) process.destroyForcibly();
        }
    }
}
