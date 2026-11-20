package com.neo4jlabs.nams.ontology;

/**
 * An Ontology without its versions.
 *
 * @param id the Ontology's identity
 * @param name its name
 * @param description its description, or null
 * @param workspaceId the workspace that owns it, or null for a system template
 * @param system whether it is a system template
 * @param sourceSha the source revision of a system template, or null
 * @param createdBy who made it, or null
 * @param createdAt when it was made, as the service writes it, or null
 * @param deletedAt when it was deleted, as the service writes it, or null
 */
public record OntologyRecord(
        String id,
        String name,
        String description,
        String workspaceId,
        boolean system,
        String sourceSha,
        String createdBy,
        String createdAt,
        String deletedAt) {}
