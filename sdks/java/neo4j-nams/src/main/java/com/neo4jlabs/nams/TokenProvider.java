package com.neo4jlabs.nams;

import java.util.concurrent.CompletableFuture;

/**
 * Supplies the bearer token of each REST request in place of an API key: a user token, which the workspace operations
 * that refuse API keys need. The bridge transport sends the API key.
 */
@FunctionalInterface
public interface TokenProvider {
    /**
     * Returns the token for the next request. The REST transport calls it before each request and each retry. When the
     * provider throws or its future fails, the operation fails with a {@code MemoryClientException} whose cause is that
     * failure; when the token is null or blank, it fails with a {@code MemoryClientException} too.
     *
     * @return a future containing the token
     */
    CompletableFuture<String> token();
}
