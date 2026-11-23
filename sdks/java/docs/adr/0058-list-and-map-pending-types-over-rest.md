---
status: accepted
---

# List and map pending types over REST

A type that extraction meets and the active Ontology version does not declare becomes a pending type, in the Ontology's review queue, unless the version is strict and refuses it. NAMS 2.4.1 lists the pending types of the workspace's active version with `GET /v1/ontologies/pending-types`, and those of every version of one Ontology with `GET /v1/ontologies/{id}/pending-types`, both as `{pending_types}`, the most often seen first. `POST /v1/ontologies/{id}/pending-types/{ptId}/map` maps one to an entity type that the Ontology declares: NAMS stores a new revision with the type's label as an extraction alias of the target, marks the type mapped, and answers with the revision. It answers 404 for a pending type that was not met under a version of the Ontology, 403 for a system template, and 422 for a target that the Ontology does not declare. The pinned spec now declares the pending type with its identity, label, status, count, version, first Entity and first time, where the spec of [ADR 0048](0048-manage-ontologies-over-rest.md) declared the lists without fields.

`OntologyClient` gains `listPendingTypes()`, `listPendingTypes(String ontologyId)` and `mapPendingType(String ontologyId, String pendingTypeId, String target)`, the names that the other five SDKs use. The two lists are one name with an overload, as the other SDKs take the Ontology as an option of one method, and as `searchMessages` sends one of two operations. Each returns an immutable list of `PendingType` records, empty when NAMS sends none; NAMS does not page them. A blank Ontology ID throws `IllegalArgumentException` on both transports, as a blank user ID does, and as the other SDKs refuse one: their transports read an empty ID as none, which would list the active version's types. `mapPendingType` returns the revision as an `OntologyVersion`, read as `create` reads one, and leaves the workspace's binding as it is: `activate` binds the revision. The 404 fails the future with a plain `MemoryServiceException`, as for any other operation that is not a read the bridge answers with null.

A pending type's status is a string. The pinned spec names pending, review, rejected and mapped in its description but declares no enum, so a status that NAMS adds reads as it is, as [ADR 0054](0054-type-skills-results-and-catch-up-ontology-and-workspace-answers.md) has it for the statuses of the Skills answers. Its first time stays the string that NAMS writes, as for the other Ontology times, and its version and first Entity stay strings, as the Ontology identities are.

The TCK bridge protocol has no pending-type method, so each operation completes its future with `NotSupportedException` on the bridge transport before any request, as the other Ontology operations do.

This amends ADR 0048, whose client read no pending type.

## Considered options

- **An enum of the four statuses.** The spec declares none, and an enum reads a status that NAMS adds as null, as `ExtractionState` does for a state that the spec declares.
- **Two names, such as `listOntologyPendingTypes`.** The other five SDKs have one method for both lists, so the names would differ by language.
- **A nullable Ontology identity on one method.** A null would mean the active version, which the overload without it says plainly.
