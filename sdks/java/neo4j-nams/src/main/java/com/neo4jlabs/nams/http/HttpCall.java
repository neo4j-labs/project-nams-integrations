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
    /** The HTTP method: {@code GET}, {@code POST}, {@code PUT}, or {@code DELETE}. */
    String method();

    /** The absolute URI template, with {@code {name}} variables. */
    String uriTemplate();

    /** The values of the template variables, keyed by name; each is a UUID, Integer, or String. */
    Map<String, Object> uriVariables();

    /** The memory headers sent with the request. */
    Map<String, String> headers();

    /** The request body; {@link NoBody} for {@code GET} and {@code DELETE}. */
    Body body();

    /**
     * Expands the template with the variables, UTF-8 percent-encoding String values.
     *
     * @return the absolute URI to request
     * @throws IllegalArgumentException if a template variable has no value
     */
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

    /** A request body with no content. */
    record NoBody() implements Body {}

    /**
     * A request body of raw bytes.
     *
     * <p>The record takes ownership of the array: it neither copies the array nor compares its contents, so callers must not modify it after passing it in or reading it (Effective Java, Item 50).
     */
    @SuppressWarnings("ArrayRecordComponent")
    record ByteArrayBody(byte[] body) implements Body {}

    /**
     * Creates a {@code GET} request with no body. Performs no I/O; nothing is sent until a transport
     * sends it.
     *
     * @param uriTemplate the absolute URI template
     * @param uriVariables the template variable values; each must be a UUID, Integer, or String
     * @param headers the memory headers
     * @return the request
     * @throws IllegalArgumentException if a variable value is not a UUID, Integer, or String
     */
    static HttpCall get(String uriTemplate, Map<String, Object> uriVariables, Map<String, String> headers) {
        return new HttpCallRecord("GET", uriTemplate, uriVariables, headers, new NoBody());
    }

    /**
     * Creates a {@code POST} request with the given body. Performs no I/O; nothing is sent until a
     * transport sends it.
     *
     * @param uriTemplate the absolute URI template
     * @param uriVariables the template variable values; each must be a UUID, Integer, or String
     * @param headers the memory headers
     * @param body the request body
     * @return the request
     * @throws IllegalArgumentException if a variable value is not a UUID, Integer, or String
     */
    static HttpCall post(String uriTemplate, Map<String, Object> uriVariables, Map<String, String> headers, Body body) {
        return new HttpCallRecord("POST", uriTemplate, uriVariables, headers, body);
    }

    /**
     * Creates a {@code PUT} request with the given body. Performs no I/O; nothing is sent until a
     * transport sends it.
     *
     * @param uriTemplate the absolute URI template
     * @param uriVariables the template variable values; each must be a UUID, Integer, or String
     * @param headers the memory headers
     * @param body the request body
     * @return the request
     * @throws IllegalArgumentException if a variable value is not a UUID, Integer, or String
     */
    static HttpCall put(String uriTemplate, Map<String, Object> uriVariables, Map<String, String> headers, Body body) {
        return new HttpCallRecord("PUT", uriTemplate, uriVariables, headers, body);
    }

    /**
     * Creates a {@code DELETE} request with no body. Performs no I/O; nothing is sent until a transport
     * sends it.
     *
     * @param uriTemplate the absolute URI template
     * @param uriVariables the template variable values; each must be a UUID, Integer, or String
     * @param headers the memory headers
     * @return the request
     * @throws IllegalArgumentException if a variable value is not a UUID, Integer, or String
     */
    static HttpCall delete(String uriTemplate, Map<String, Object> uriVariables, Map<String, String> headers) {
        return new HttpCallRecord("DELETE", uriTemplate, uriVariables, headers, new NoBody());
    }
}
