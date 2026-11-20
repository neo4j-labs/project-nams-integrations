package com.neo4jlabs.nams.skill;

/**
 * A node that grounds a claim or a step.
 *
 * @param id the node
 * @param kind for a claim, the kind of memory; for a step, the node's label
 * @param summary its name or text, with PII redacted
 */
public record SkillProvenanceSource(String id, String kind, String summary) {}
