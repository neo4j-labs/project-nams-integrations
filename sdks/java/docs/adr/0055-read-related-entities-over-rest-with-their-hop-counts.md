---
status: accepted
---

# Read related Entities over REST, with their hop counts

NAMS 2.4.1 has `GET /v1/entities/{id}/related` since NAMS #508. It walks the relationships between Entities from one Entity, in both directions, up to `depth` hops, 1 through 3 and 1 by default. It takes one `relationshipType`, which it normalizes as `POST /v1/relationships` does, a `userId`, and a `limit`, 1 through 200 and 50 by default. It answers with the Entities nearest first, each with the fields that `GET /v1/entities/{id}` declares and its `hops`, the length of its shortest path from the start Entity, and with `truncated`, which is true when the walk reached more Entities than it returns. It answers 404 for an unknown Entity, or for one outside the user's memory. Over REST, `getRelatedEntities` sends it, where [ADR 0029](0029-group-operations-into-the-namespaces-of-the-other-sdks.md) had it fail with `NotSupportedException`. The bridge still posts `get_related_entities`.

`getRelatedEntities(UUID)` and `getRelatedEntities(UUID, String, int)` are replaced by `getRelatedEntities(RelatedEntityLookup)`, a record of the start Entity, the relationship type, the depth, the limit, and the user ID. As [ADR 0050](0050-scope-each-operation-to-one-user.md) has it for every operation that takes a user, the record has only that constructor and the method no overload without it, so each call names its user, or passes null. The method returns a `RelatedEntityList`, of `RelatedEntity` records and `truncated`, where it returned a `List<Entity>`. A `RelatedEntity` holds the `Entity` and its hop count. The client reads the identity, name, type, description, creation time, and user ID of each Entity, as it reads them for `getEntity`.

On REST, a depth outside 1 through 3 throws `IllegalArgumentException` before the method returns a future, as `addStep` refuses a step that NAMS cannot store ([ADR 0041](0041-add-a-reasoning-step-over-rest.md)). A limit goes to the service as given, which refuses one outside 1 through 200 with its `invalid_limit`. A 404 fails the future with the service's failure, a plain `MemoryServiceException`: the bridge protocol answers `get_related_entities` with a list, not with null, so the 404 is not an empty result as it is for `getTraceWithSteps` ([ADR 0043](0043-read-a-reasoning-trace-with-its-steps-over-rest.md)), and a caller can tell an unknown Entity from one with no relationships.

The bridge protocol's `get_related_entities` takes the Entity, the relationship type, and the depth, and answers with the Entities alone. On the bridge, a limit fails the future with `NotSupportedException` without a request, as [ADR 0053](0053-refuse-on-the-bridge-the-paging-and-filter-options-that-only-nams-takes.md) has it for the options that only NAMS takes, and a user ID does as ADR 0050 has it. The bridge sends any depth. Each `RelatedEntity` has no hop count, and `truncated` is false, as for `EntityList`.

The other five SDKs map the operation alike, and return the related Entities and `truncated`, with each Entity's hop count.

This amends ADR 0029.

## Considered options

- **A list of Entities, as before.** It drops `truncated`, so a caller cannot tell a walk cut off at the limit from a full one, and it drops the hop count, by which NAMS orders the result.
- **An `EntityList`, as `listEntities` returns.** Its Entities have no hop count, and its `truncated` is the client's guess from the limit, where this operation's comes from the service.
- **A hop count on `Entity`.** Every other Entity read would carry a component that is always empty.
- **An empty list for a 404.** The bridge reference answers an unknown Entity with an empty list, but over REST that would hide an Entity that is unknown or outside the user's memory.
- **Keep `getRelatedEntities(UUID)` and `getRelatedEntities(UUID, String, int)` beside the lookup.** Their result type changes anyway, so they would not keep a caller compiling, and ADR 0050 gives an operation that takes a user no overload without one.
