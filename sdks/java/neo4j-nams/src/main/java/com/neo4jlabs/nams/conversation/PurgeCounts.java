package com.neo4jlabs.nams.conversation;

/**
 * What a purge removed beyond the Conversation's own content.
 *
 * @param entities the number of Entities removed
 * @param relationships the number of relationships between Entities removed
 * @param aliases the number of aliases of the removed Entities
 */
public record PurgeCounts(long entities, long relationships, long aliases) {}
