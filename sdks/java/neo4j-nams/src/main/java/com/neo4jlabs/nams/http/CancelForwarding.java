package com.neo4jlabs.nams.http;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * Passes a cancel of an operation's future down to the REST calls it waits on. A stage chained after a call
 * does not cancel the call when it is cancelled itself, so a pending retry of the call would run on.
 */
final class CancelForwarding {
    private final List<CompletableFuture<?>> calls = new ArrayList<>();
    private boolean cancelled;

    /** Returns {@code call}, which a cancel of the operation also cancels. */
    synchronized <T> CompletableFuture<T> track(CompletableFuture<T> call) {
        if (cancelled) {
            call.cancel(false);
        } else {
            calls.add(call);
        }
        return call;
    }

    /** Returns {@code operation}, whose cancel cancels every call tracked so far or later. */
    <T> CompletableFuture<T> of(CompletableFuture<T> operation) {
        var unusedForwarding = operation.whenComplete((value, failure) -> {
            if (operation.isCancelled()) {
                cancelAll();
            }
        });
        return operation;
    }

    private synchronized void cancelAll() {
        cancelled = true;
        calls.forEach(call -> call.cancel(false));
    }
}
