package com.neo4jlabs.nams.review;

/**
 * The pending pairs of a source type and a target type.
 *
 * @param sourceType the source's type
 * @param targetType the target's type
 * @param count the pending pairs with these two types
 */
public record ReviewTypeConflict(String sourceType, String targetType, int count) {}
