---
status: accepted
---

# Page Entities by cursor, filter the graph, and count Entities over REST

NAMS now declares the reads of its Entity list and graph. `GET /v1/entities` sorts by `name`, `type`, `confidence` or `updatedAt`, in either order, keeps the Entities created between `from` and `to`, and pages by cursor: it sends a `next_cursor` whenever the page is full, and an empty one when no more follow. `GET /v1/entities/graph` takes a `type` and the same creation times, and sends its own `truncated`. `GET /v1/entities/count` counts the Entities, leaving out those merged into another. NAMS also declares an Entity's `confidence`, `sourceStage` and `userId` nullable: an Entity added without extraction has neither of the first two, and a shared Entity no user.

- `listEntities` returns an `EntityPage`: the Entities and the `nextCursor` that NAMS sends, null when it is empty, as `ConversationPage` does since [ADR 0036](0036-page-conversations-and-cypher-rows-and-flag-cut-off-reads.md). `EntityList` and its `truncated`, which the client computed from the limit, are removed: NAMS sets the cursor exactly when the page is full, so a present cursor says what `truncated` said. The client never follows the cursor, so one call is one request.
- `ListEntities` gains `sort` (an `EntitySort`), `order` (a `SortOrder`), `cursor`, and `from` and `to`, each an `Instant` that the client sends as `Instant.toString()` writes it, in UTC. `ListEntities(type, limit, userId)` stays.
- `getEntityGraph(GetEntityGraph)` takes the limit, the user ID, the type and the creation times in one record, and replaces `getEntityGraph(String)` and `getEntityGraph(int, String)`: beside a third overload, the call for every user's graph, `getEntityGraph(null)`, would not compile, since null fits both a `String` and the record, and [ADR 0050](0050-scope-each-operation-to-one-user.md) leaves no overload without a user. `GetEntityGraph(userId)` and `GetEntityGraph(limit, userId)` keep those calls short. `EntityGraph.truncated()` is the `truncated` that NAMS sends.
- `countEntities(String userId)` returns the count as a `Long`.
- `Entity` gains `confidence` and `sourceStage`, read from each REST answer that declares them, and null when NAMS sends null, as the other five SDKs read them. The bridge protocol's Entity has neither, so they are null there.

The client checks none of these values: NAMS refuses an unknown sort or order with its 400, and an `Instant` is always a time that NAMS reads. Nothing has been published under `com.neo4jlabs:neo4j-nams`, so the removed types and overloads go without deprecation, as in ADR 0050.

The TCK bridge protocol's `list_entities` takes only a type and a limit, its `get_entity_graph` takes nothing, and it has no count. On the bridge, a sort, an order, a cursor or a creation time of `listEntities`, and a limit, a type or a creation time of `getEntityGraph`, fail the future with `NotSupportedException` without a request, as [ADR 0053](0053-refuse-on-the-bridge-the-paging-and-filter-options-that-only-nams-takes.md) has it; a user ID fails first, as before. `countEntities` fails the same way, since the protocol has no method for it.

The other five SDKs map the same operations and options, and take the creation times as their language's date-time type.

This amends ADR 0029, ADR 0036, ADR 0050 and ADR 0053.

## Considered options

- **Keep `truncated` on the page beside the cursor.** The two would always agree, and a caller would have two ways to ask whether to read on.
- **Take the creation times as Strings**, as NAMS reads them with Cypher `datetime()`, which also takes a date alone and a zone name. A caller would learn of a value that NAMS cannot read only from its 400, and the other SDKs take their language's date-time type.
- **Keep `getEntityGraph(String)` and `getEntityGraph(int, String)` beside the record.** Every caller of every user's graph would have to write `getEntityGraph((String) null)`.
- **Add `confidence` and `sourceStage` to a new type** rather than to `Entity`. Every read of an Entity would then return one of two types for the same thing.
