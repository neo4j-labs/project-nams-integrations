package com.neo4jlabs.nams.exception;

/**
 * Base type of every failure the client reports itself.
 *
 * <p>It is thrown by the blocking {@code await} helpers when the wait is interrupted, times out, or the
 * operation fails, and it completes an operation's future when the request could not be encoded or
 * sent. Service failures are the subtype {@link MemoryServiceException}.
 */
public class MemoryClientException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    public MemoryClientException(String message) {
        super(message);
    }

    public MemoryClientException(String message, Throwable cause) {
        super(message, cause);
    }
}
