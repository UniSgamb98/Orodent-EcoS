package com.orodent.ecos.core;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;

class DiagnosticLogTest {
    @Test
    void recordsOperationReferenceAndCompleteRootCauseWithoutAsyncWrappers() {
        var bytes = new ByteArrayOutputStream();
        var root = new IllegalStateException("write failed", new IOException("file locked"));
        DiagnosticLog.write(
                new PrintStream(bytes, true, StandardCharsets.UTF_8),
                "Claricom invio\nnon una nuova riga",
                "lavoro=42\r lotto=260922",
                new CompletionException(new ExecutionException(root)));
        String log = bytes.toString(StandardCharsets.UTF_8);
        String header = log.lines().findFirst().orElseThrow();
        assertDoesNotThrow(() -> java.time.Instant.parse(header.substring(0, header.indexOf(' '))));
        assertTrue(header.contains(" ERROR ["));
        assertTrue(header.endsWith("Claricom invio non una nuova riga | lavoro=42  lotto=260922"));
        assertTrue(log.contains("java.lang.IllegalStateException: write failed"));
        assertTrue(log.contains("Caused by: java.io.IOException: file locked"));
        assertTrue(log.contains("DiagnosticLogTest.java:"));
        assertFalse(log.contains("CompletionException"));
        assertFalse(log.contains("ExecutionException"));
    }

    @Test
    void successAndCancellationDoNotProduceErrorLogs() {
        var bytes = new ByteArrayOutputStream();
        var output = new PrintStream(bytes);
        DiagnosticLog.write(output, "lettura", null, null);
        DiagnosticLog.write(
                output, "lettura", null, new CompletionException(new CancellationException()));
        assertEquals("", bytes.toString(StandardCharsets.UTF_8));
    }

    @Test
    void unavailableDiagnosticStreamDoesNotInterruptTheOperation() {
        var broken =
                new PrintStream(OutputStream.nullOutputStream()) {
                    @Override
                    public void println(String value) {
                        throw new IllegalStateException("closed");
                    }
                };
        assertDoesNotThrow(
                () -> DiagnosticLog.write(broken, "salvataggio", "42", new IOException("failed")));
    }
}
