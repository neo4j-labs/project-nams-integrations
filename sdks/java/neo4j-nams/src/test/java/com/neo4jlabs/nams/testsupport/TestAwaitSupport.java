package com.neo4jlabs.nams.testsupport;

import com.neo4jlabs.nams.MemoryClient;

import java.time.Duration;
import java.util.concurrent.CompletableFuture;

public class TestAwaitSupport {

    public static <T> T await(CompletableFuture<T> future) {
        return MemoryClient.await(future, Duration.ofSeconds(2));
    }
}
