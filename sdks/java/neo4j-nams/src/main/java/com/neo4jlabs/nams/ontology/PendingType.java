package com.neo4jlabs.nams.ontology;

/**
 * A type that extraction met and an Ontology version did not declare, in the Ontology's review queue. Its status is a
 * string, so a status that the service adds reads as it is.
 *
 * @param id the pending type's identity, which {@link OntologyClient#mapPendingType(String, String, String)} takes
 * @param label the type as extraction named it
 * @param status pending, review, rejected or mapped, as the service names it
 * @param count how many times extraction has met the type
 * @param versionId the Ontology version that extraction met the type under
 * @param firstSeenEntityId the Entity that extraction first met the type on, as the service writes it
 * @param firstSeenAt when extraction first met the type, as the service writes it
 */
public record PendingType(
        String id,
        String label,
        String status,
        long count,
        String versionId,
        String firstSeenEntityId,
        String firstSeenAt) {}
