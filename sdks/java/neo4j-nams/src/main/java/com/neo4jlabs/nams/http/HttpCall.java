package com.neo4jlabs.nams.http;

import java.net.URI;
import java.util.Map;

/**
 * One memory request: a method ({@code GET}, {@code POST}, {@code PUT}, or
 * {@code DELETE}), an absolute URI template with UUID, Integer, or String
 * variables, the memory headers, and a body. String variables are UTF-8
 * percent-encoded, leaving only RFC 3986 unreserved characters literal.
 */
public sealed interface HttpCall permits HttpCallRecord {
    String method();

    String uriTemplate();

    Map<String, Object> uriVariables();

    Map<String, String> headers();

    Body body();

    URI uri();

    /**
     * A request body. The memory client sends {@link NoBody} or
     * {@link ByteArrayBody}; transports send the bytes of any body other than
     * {@code NoBody}.
     */
    interface Body {
        default byte[] body() {
            return new byte[] {};
        }
    }

    record NoBody() implements Body {}

    /**
     * A request body of raw bytes.
     *
     * <p>The record takes ownership of the array: it neither copies the array nor compares its contents, so callers must not modify it after passing it in or reading it (Effective Java, Item 50).
     */
    @SuppressWarnings("ArrayRecordComponent")
    record ByteArrayBody(byte[] body) implements Body {}

    static HttpCall get(String uriTemplate, Map<String, Object> uriVariables, Map<String, String> headers) {
        return new HttpCallRecord("GET", uriTemplate, uriVariables, headers, new NoBody());
    }

    static HttpCall post(String uriTemplate, Map<String, Object> uriVariables, Map<String, String> headers, Body body) {
        return new HttpCallRecord("POST", uriTemplate, uriVariables, headers, body);
    }

    static HttpCall put(String uriTemplate, Map<String, Object> uriVariables, Map<String, String> headers, Body body) {
        return new HttpCallRecord("PUT", uriTemplate, uriVariables, headers, body);
    }

    static HttpCall delete(String uriTemplate, Map<String, Object> uriVariables, Map<String, String> headers) {
        return new HttpCallRecord("DELETE", uriTemplate, uriVariables, headers, new NoBody());
    }
}
