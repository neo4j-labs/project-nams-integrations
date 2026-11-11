package com.neo4jlabs.nams.entity;

import java.util.UUID;

/**
 * The outcome of scoring an Entity.
 *
 * @param id the scored Entity
 * @param updated whether the feedback was stored
 */
public record EntityFeedbackResult(UUID id, boolean updated) {}
