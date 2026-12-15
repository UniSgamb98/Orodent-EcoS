package com.orodent.ecos.module.view;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import java.util.*;
import java.util.concurrent.*;

class FxRequestsTest {
    private final Queue<Runnable> ui = new ArrayDeque<>();
    private final FxRequests requests = new FxRequests(ui::add);
    private final List<String> shown = new ArrayList<>();

    private void drain() {
        while (!ui.isEmpty()) ui.remove().run();
    }

    @Test
    void newestReadWinsEvenWhenOldCompletionIsAlreadyQueued() {
        var old = new CompletableFuture<String>();
        var latest = new CompletableFuture<String>();
        requests.read("detail", old, (value, error) -> shown.add(value));
        old.complete("old");
        requests.read("detail", latest, (value, error) -> shown.add(value));
        latest.complete("new");
        drain();
        assertEquals(List.of("new"), shown);
    }

    @Test
    void independentLanesDoNotInvalidateEachOther() {
        var detail = new CompletableFuture<String>();
        var list = new CompletableFuture<String>();
        requests.read("detail", detail, (v, e) -> shown.add(v));
        requests.read("list", list, (v, e) -> shown.add(v));
        list.complete("list");
        detail.complete("detail");
        drain();
        assertEquals(List.of("list", "detail"), shown);
    }

    @Test
    void invalidationDropsFailuresAndLateResultsWithoutCancellingWork() {
        var operation = new CompletableFuture<String>();
        requests.read("disc", operation, (v, e) -> fail("stale completion"));
        requests.invalidate("disc");
        assertFalse(operation.isCancelled());
        operation.completeExceptionally(new IllegalArgumentException("old failure"));
        drain();
    }

    @Test
    void closeSuppressesQueuedCallbacksButWorkStillFinishes() {
        var operation = new CompletableFuture<String>();
        requests.read("detail", operation, (v, e) -> fail("closed view"));
        requests.close();
        assertTrue(operation.complete("saved"));
        drain();
        assertFalse(operation.isCancelled());
    }

    @Test
    void reusingTheSameFutureStillAssignsDistinctRequestIdentities() {
        var operation = new CompletableFuture<String>();
        requests.read("detail", operation, (v, e) -> shown.add("old"));
        requests.read("detail", operation, (v, e) -> shown.add("new"));
        operation.complete("done");
        drain();
        assertEquals(List.of("new"), shown);
    }

    @Test
    void completionRunsThroughDispatcherAndUnwrapsOnlyAsyncWrappers() {
        var root = new IllegalArgumentException("invalid");
        FxCompletion.onComplete(
                CompletableFuture.failedFuture(
                        new CompletionException(new ExecutionException(root))),
                ui::add,
                (value, error) -> {
                    assertSame(root, error);
                    shown.add("handled");
                });
        assertTrue(shown.isEmpty());
        drain();
        assertEquals(List.of("handled"), shown);
        assertSame(root, FxCompletion.unwrap(root));
        assertNull(FxCompletion.unwrap(null));
    }

    @Test
    void failedOperationIsLoggedEvenWhenViewClosesBeforeCompletion() {
        var bytes = new java.io.ByteArrayOutputStream();
        var original = System.err;
        var operation = new CompletableFuture<String>();
        try (var output = new java.io.PrintStream(bytes)) {
            System.setErr(output);
            requests.read(
                    "disc",
                    "lotto=260922 disco=7",
                    operation,
                    (value, error) -> fail("closed view"));
            requests.close();
            operation.completeExceptionally(new IllegalStateException("read failed"));
            drain();
        } finally {
            System.setErr(original);
        }
        String log = bytes.toString(java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(log.contains("Lettura / disc | lotto=260922 disco=7"));
        assertTrue(log.contains("IllegalStateException: read failed"));
        assertFalse(operation.isCancelled());
    }
}
