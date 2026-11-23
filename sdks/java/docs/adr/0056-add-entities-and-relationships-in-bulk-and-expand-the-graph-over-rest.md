---
status: accepted
---

# Add Entities and relationships in bulk, and expand the graph, over REST

NAMS 2.4.1 has three operations that the client did not send: `POST /v1/entities/bulk`, `POST /v1/relationships/bulk` and `POST /v1/graph/expand`. The TCK bridge protocol, at the pinned TCK commit, has no Bridge Method for any of them, so they are REST only, as [ADR 0034](0034-manage-api-keys-on-rest-only.md) has it: on the bridge each completes its future with `NotSupportedException` without a request.

`bulkAddEntities(List<NewEntity>)` sends up to 100 Entities in one request. NAMS creates them in order, through the same resolution as `addEntity`, so an Entity resolves against those before it and a duplicate in the list merges. Each `NewEntity` carries its own user ID, as NAMS takes it, so one call can write the memory of several users. `bulkAddRelationships(List<NewRelationship>)` does the same for relationships: a `NewRelationship` has the two Entities, the type, an optional confidence, the properties, and its own user ID.

NAMS answers a bulk call with 200, never stops the batch at an item it refuses, and reports each item at its index: a `BulkEntityOutcome` with the Entity's identity and resolution (`created`, `merged` with the Entity it was merged into, or `review_pending` with the Entity it was queued against), or a `BulkRelationshipOutcome` with the relationship's identity, and for either the error that NAMS gives for an item it did not write. The client returns them with NAMS's counts in a `BulkEntitiesResult` or a `BulkRelationshipsResult`, and completes the future normally when some items failed: NAMS has written the others, and a POST is never sent again, so a failure of the whole call would hide what was written. A failure of the request itself, such as NAMS's 400 for an empty list or one longer than 100, or its 409 or 503, fails the future as for any operation ([ADR 0030](0030-type-rest-failures-and-retry-refusals.md)). The client sends a list of any length, and leaves the limit of 100 to NAMS.

`NewEntity` gains `properties`, the Entity's typed property values, which NAMS stores as strings and validates against the active Ontology's required properties. `addEntity` sends them too. The bridge protocol's `add_entity` has no field for them, so on the bridge a `NewEntity` with properties fails the future with `NotSupportedException` without a request, as [ADR 0053](0053-refuse-on-the-bridge-the-paging-and-filter-options-that-only-nams-takes.md) has it for the options that only NAMS takes. `NewEntity(String, String, String, String)` stays, with no properties.

`expandGraph(GraphExpansion)` reads the neighbourhood of a node of any memory label: an Entity, a Message, a Conversation, an Agent Step, a Reasoning Trace and so on. A `GraphExpansion` has the node, the nodes already shown, an optional depth and an optional user ID. On REST a depth outside 1 through 3 throws `IllegalArgumentException` before the method returns a future, as `getRelatedEntities` does ([ADR 0055](0055-read-related-entities-over-rest-with-their-hop-counts.md)); without one NAMS walks one hop. The client sends the loaded nodes as given, and leaves NAMS's limit of 1000 to NAMS. The `ExpandedGraph` holds the new neighbours as `ExpandedNode` records, each with its identity, labels and properties, the relationships among them, the node and the loaded nodes as `ExpandedEdge` records, and `truncated`, `total` and `shown`: NAMS returns 200 new neighbours at most, and `truncated` is true when it found more than it returned. A node's identity is a String, since a node of another label than Entity need not have a UUID.

A node's properties are an immutable map of what NAMS stores on the node, with their keys as written, since the spec declares them as an open object and the properties of a node depend on its label. The client reads the identity, labels, and properties of a node and the fields of an edge that the spec declares, and nothing else.

The other five SDKs map the three operations alike, with one outcome per item, the counts, and the same truncation.

This amends ADR 0029.

## Considered options

- **Fail the future when NAMS reports a failed item.** NAMS has written the other items, so a caller would have to read the written ones from the failure, and a call sent again would assert them again.
- **Split a list longer than 100 into several calls.** The calls would not be atomic: a refusal of the second, after the first was written, would fail the operation with part of it done. The client would also hard-code a limit that a NAMS release can change.
- **Refuse a list longer than 100, or more than 1000 loaded nodes, before any request.** It would hard-code limits that NAMS checks and reports.
- **One user for the whole bulk call.** NAMS takes a user on each item, and one call could then not write the memory of several users.
- **Type each node by its label.** The spec declares no properties per label, so the types would read fields that the spec does not declare.
- **Report NAMS's truncation as it sends it, an object of the node, `shown` and `total`.** `truncated` is a boolean on every other capped read of the client, so a caller tests it the same way here; the counts are beside it.
