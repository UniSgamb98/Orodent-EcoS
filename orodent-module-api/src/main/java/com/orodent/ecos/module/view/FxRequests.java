package com.orodent.ecos.module.view;

import javafx.application.Platform;

import java.util.*;
import java.util.concurrent.*;
import java.util.function.BiConsumer;

/**
 * UI-thread-owned read lanes. A newer request supersedes only its own lane, including callbacks
 * already queued on the UI thread. Invalidation never cancels JDBC work or in-flight writes.
 */
public final class FxRequests implements AutoCloseable {
    private final Map<String, Object> active = new HashMap<>();
    private final Executor dispatcher;
    private final String context;
    private boolean closed;

    public FxRequests() {
        this("Lettura", Platform::runLater);
    }

    public FxRequests(String context) {
        this(context, Platform::runLater);
    }

    FxRequests(Executor dispatcher) {
        this("Lettura", dispatcher);
    }

    private FxRequests(String context, Executor dispatcher) {
        this.context = context;
        this.dispatcher = dispatcher;
    }

    public <T> void read(
            String lane, CompletionStage<T> operation, BiConsumer<T, Throwable> callback) {
        read(lane, null, operation, callback);
    }

    public <T> void read(
            String lane,
            String reference,
            CompletionStage<T> operation,
            BiConsumer<T, Throwable> callback) {
        if (closed) return;
        Object ticket = new Object();
        active.put(lane, ticket);
        FxCompletion.onComplete(
                context + " / " + lane,
                reference,
                operation,
                dispatcher,
                (value, error) -> {
                    if (closed || active.get(lane) != ticket) return;
                    active.remove(lane);
                    callback.accept(value, error);
                });
    }

    public void invalidate(String lane) {
        active.remove(lane);
    }

    public void clear() {
        active.clear();
    }

    @Override
    public void close() {
        closed = true;
        active.clear();
    }
}
