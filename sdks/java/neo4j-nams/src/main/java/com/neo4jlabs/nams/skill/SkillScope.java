package com.neo4jlabs.nams.skill;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * The slice of memory that a Skill is distilled from. Each factory builds one {@link SkillScopeType}; the service
 * refuses a scope that lacks what its type needs.
 *
 * @param type what the distillation reads
 * @param conversationIds the Conversations of a {@link SkillScopeType#CONVERSATIONS} scope; empty for another type
 * @param traceIds the reasoning traces of a {@link SkillScopeType#TRACES} scope, read with their steps and the
 *        Messages they brought; empty for another type
 * @param entityId the Entity of an {@link SkillScopeType#ENTITY} scope, or null
 * @param ontologyClass the ontology class of an {@link SkillScopeType#ONTOLOGY_CLASS} scope, or null
 * @param from the start of a {@link SkillScopeType#TIME} scope, or null
 * @param to the end of a {@link SkillScopeType#TIME} scope, or null
 * @param userId the user whose memory alone is read, with any type, or null for every user
 * @param focusEntityIds the Entities that narrow a new version to one community of steps; empty for none
 */
public record SkillScope(
        SkillScopeType type,
        List<UUID> conversationIds,
        List<UUID> traceIds,
        UUID entityId,
        String ontologyClass,
        Instant from,
        Instant to,
        String userId,
        List<UUID> focusEntityIds) {
    public SkillScope {
        Objects.requireNonNull(type, "type");
        conversationIds = conversationIds == null ? List.of() : List.copyOf(conversationIds);
        traceIds = traceIds == null ? List.of() : List.copyOf(traceIds);
        focusEntityIds = focusEntityIds == null ? List.of() : List.copyOf(focusEntityIds);
    }

    /**
     * Returns a scope of the whole workspace.
     *
     * @return a {@link SkillScopeType#WORKSPACE} scope
     */
    public static SkillScope workspace() {
        return new SkillScope(SkillScopeType.WORKSPACE, null, null, null, null, null, null, null, null);
    }

    /**
     * Returns a scope of some Conversations.
     *
     * @param conversationIds the Conversations to read
     * @return a {@link SkillScopeType#CONVERSATIONS} scope
     * @throws NullPointerException if {@code conversationIds} is or holds null
     */
    public static SkillScope conversations(List<UUID> conversationIds) {
        Objects.requireNonNull(conversationIds, "conversationIds");
        return new SkillScope(SkillScopeType.CONVERSATIONS, conversationIds, null, null, null, null, null, null, null);
    }

    /**
     * Returns a scope of some reasoning traces, with their steps and the Messages they brought.
     *
     * @param traceIds the traces to read
     * @return a {@link SkillScopeType#TRACES} scope
     * @throws NullPointerException if {@code traceIds} is or holds null
     */
    public static SkillScope traces(List<UUID> traceIds) {
        Objects.requireNonNull(traceIds, "traceIds");
        return new SkillScope(SkillScopeType.TRACES, null, traceIds, null, null, null, null, null, null);
    }

    /**
     * Returns a scope of one Entity.
     *
     * @param entityId the Entity to read
     * @return an {@link SkillScopeType#ENTITY} scope
     * @throws NullPointerException if {@code entityId} is null
     */
    public static SkillScope entity(UUID entityId) {
        Objects.requireNonNull(entityId, "entityId");
        return new SkillScope(SkillScopeType.ENTITY, null, null, entityId, null, null, null, null, null);
    }

    /**
     * Returns a scope of the Entities of one ontology class.
     *
     * @param ontologyClass the class to read
     * @return an {@link SkillScopeType#ONTOLOGY_CLASS} scope
     * @throws NullPointerException if {@code ontologyClass} is null
     */
    public static SkillScope ontologyClass(String ontologyClass) {
        Objects.requireNonNull(ontologyClass, "ontologyClass");
        return new SkillScope(SkillScopeType.ONTOLOGY_CLASS, null, null, null, ontologyClass, null, null, null, null);
    }

    /**
     * Returns a scope of the memory recorded in a period.
     *
     * @param from the start of the period
     * @param to the end of the period
     * @return a {@link SkillScopeType#TIME} scope
     * @throws NullPointerException if {@code from} or {@code to} is null
     */
    public static SkillScope time(Instant from, Instant to) {
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(to, "to");
        return new SkillScope(SkillScopeType.TIME, null, null, null, null, from, to, null, null);
    }

    /**
     * Returns this scope narrowed to one user's memory.
     *
     * @param userId the user, or null for every user
     * @return a copy of this scope with the user
     */
    public SkillScope withUserId(String userId) {
        return new SkillScope(
                type, conversationIds, traceIds, entityId, ontologyClass, from, to, userId, focusEntityIds);
    }

    /**
     * Returns this scope narrowed to the community of steps around some Entities, for a new version of a Skill.
     *
     * @param focusEntityIds the Entities, or null for none
     * @return a copy of this scope with the Entities
     * @throws NullPointerException if {@code focusEntityIds} holds null
     */
    public SkillScope withFocusEntityIds(List<UUID> focusEntityIds) {
        return new SkillScope(
                type, conversationIds, traceIds, entityId, ontologyClass, from, to, userId, focusEntityIds);
    }

    public Optional<UUID> getEntityId() {
        return Optional.ofNullable(entityId);
    }

    public Optional<String> getOntologyClass() {
        return Optional.ofNullable(ontologyClass);
    }

    public Optional<Instant> getFrom() {
        return Optional.ofNullable(from);
    }

    public Optional<Instant> getTo() {
        return Optional.ofNullable(to);
    }

    public Optional<String> getUserId() {
        return Optional.ofNullable(userId);
    }
}
