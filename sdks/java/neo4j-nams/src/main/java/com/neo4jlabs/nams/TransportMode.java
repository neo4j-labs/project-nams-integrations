package com.neo4jlabs.nams;

/**
 * The wire protocol a client speaks. {@link #AUTO} selects {@link #REST} when
 * the base URL path has a version segment such as {@code /v1}, and
 * {@link #BRIDGE} otherwise.
 */
public enum TransportMode {
    /** Selects the protocol from the base URL. */
    AUTO,
    /** The hosted Neo4j Agent Memory REST API. */
    REST,
    /**
     * The TCK bridge protocol ({@code POST /{snake_case_method}}) that conformance
     * servers and the TCK reference bridge speak.
     */
    BRIDGE
}
