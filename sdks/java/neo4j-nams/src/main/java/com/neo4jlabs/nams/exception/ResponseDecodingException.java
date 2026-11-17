package com.neo4jlabs.nams.exception;

/**
 * Reports a successful HTTP response whose body could not be decoded into the expected type. The
 * cause is the decoding failure.
 */
public final class ResponseDecodingException extends MemoryClientException {
    private static final long serialVersionUID = 1L;

    private final ResponseDiagnostics diagnostics;

    public ResponseDecodingException(
            String operation, int statusCode, String contentType, String responseBodyExcerpt, Throwable cause) {
        super(operation + " could not decode HTTP " + statusCode + " response", cause);
        this.diagnostics = new ResponseDiagnostics(operation, statusCode, contentType, responseBodyExcerpt);
    }

    /** The name of the operation that failed. */
    public String operation() {
        return diagnostics.operation();
    }

    /** The HTTP status of the response. */
    public int statusCode() {
        return diagnostics.statusCode();
    }

    /** The Content-Type header of the response; empty when the response has none. */
    public String contentType() {
        return diagnostics.contentType();
    }

    /** The start of the response body, kept for diagnosis. */
    public String responseBodyExcerpt() {
        return diagnostics.responseBodyExcerpt();
    }
}
