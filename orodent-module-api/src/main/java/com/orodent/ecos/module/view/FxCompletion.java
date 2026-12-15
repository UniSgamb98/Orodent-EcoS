package com.orodent.ecos.module.view;

import com.orodent.ecos.core.DiagnosticLog;

import javafx.application.Platform;

import java.util.concurrent.*;
import java.util.function.BiConsumer;

/** Delivers completion on the UI thread, preserving the underlying operation and its error. */
public final class FxCompletion {
    private FxCompletion() {}

    public static <T> void onComplete(
            CompletionStage<T> operation, BiConsumer<T, Throwable> callback) {
        onComplete("Operazione asincrona", null, operation, Platform::runLater, callback);
    }

    public static <T> void onComplete(
            String name,
            String reference,
            CompletionStage<T> operation,
            BiConsumer<T, Throwable> callback) {
        onComplete(name, reference, operation, Platform::runLater, callback);
    }

    static <T> void onComplete(
            CompletionStage<T> operation, Executor dispatcher, BiConsumer<T, Throwable> callback) {
        onComplete("Operazione asincrona", null, operation, dispatcher, callback);
    }

    static <T> void onComplete(
            String name,
            String reference,
            CompletionStage<T> operation,
            Executor dispatcher,
            BiConsumer<T, Throwable> callback) {
        operation.whenComplete(
                (value, error) -> {
                    Throwable failure = unwrap(error);
                    DiagnosticLog.failure(name, reference, failure);
                    dispatcher.execute(() -> callback.accept(value, failure));
                });
    }

    public static Throwable unwrap(Throwable failure) {
        while ((failure instanceof CompletionException || failure instanceof ExecutionException)
                && failure.getCause() != null) failure = failure.getCause();
        return failure;
    }
}
