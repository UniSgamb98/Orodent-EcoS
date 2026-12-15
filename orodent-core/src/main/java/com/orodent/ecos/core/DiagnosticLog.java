package com.orodent.ecos.core;

import java.io.PrintStream;
import java.time.Instant;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;

/** Technical failures go to stderr, captured in application.log by the packaged launcher. */
public final class DiagnosticLog {
    private DiagnosticLog() {}

    public static void failure(String operation, String reference, Throwable error) {
        write(System.err, operation, reference, error);
    }

    static void write(PrintStream output, String operation, String reference, Throwable error) {
        while ((error instanceof CompletionException || error instanceof ExecutionException)
                && error.getCause() != null) error = error.getCause();
        if (error == null || error instanceof CancellationException) return;
        // Diagnostics must never replace the original failure or interrupt a completion callback.
        try {
            synchronized (output) {
                output.println(
                        Instant.now()
                                + " ERROR ["
                                + line(Thread.currentThread().getName())
                                + "] "
                                + line(operation)
                                + (reference == null || reference.isBlank()
                                        ? ""
                                        : " | " + line(reference)));
                error.printStackTrace(output);
                output.flush();
            }
        } catch (RuntimeException ignored) {
            // Logging is best effort, including when a stream is closed or unavailable.
        }
    }

    private static String line(String value) {
        return value == null ? "" : value.replace('\r', ' ').replace('\n', ' ');
    }
}
