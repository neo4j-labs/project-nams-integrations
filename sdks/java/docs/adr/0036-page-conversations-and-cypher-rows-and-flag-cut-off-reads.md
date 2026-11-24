---
status: accepted
---

# Page conversations and Cypher rows, and flag reads that NAMS cuts off

> Amended by [ADR 0044](0044-list-reasoning-traces-over-rest-one-page-at-a-time.md): `listTraces` returns a `TracePage` in the same way, paged by offset.

> Amended by [ADR 0053](0053-refuse-on-the-bridge-the-paging-and-filter-options-that-only-nams-takes.md): on the bridge, a cursor, a Cypher offset above 0 or a graph limit fails with `NotSupportedException` without a request, where the bridge transport left it out.

> Amended by [ADR 0060](0060-page-entities-by-cursor-filter-the-graph-and-count-entities-over-rest.md): NAMS now pages `listEntities` by cursor, and it returns an `EntityPage` in place of the `EntityList`; `EntityGraph.truncated()` is the one that NAMS sends.

NAMS caps five reads, and the client returned their first page as if it were all of them. The pinned spec now declares how each is paged, and the client exposes it as the spec does, in one page per call:

- `listConversations` returns a `ConversationPage`: the Conversations and the `nextCursor` that NAMS returns, null when there are no more. `ListConversations` takes that cursor as its third component. The client never follows the cursor itself, so one call is one request.
- `query().cypher(cypher, params, offset)` sends the offset of the first row, and `CypherResult` carries `offset`, `hasMore` and `nextOffset`. NAMS returns at most 1000 rows from the offset, and none past row 10,000.
- `getConversation`, `listEntities` and `getEntityGraph` have no cursor or offset in NAMS: a conversation returns only its newest 200 Messages. `ConversationHistory`, the new `EntityList` and `EntityGraph` carry `truncated`, true when NAMS returned as many items as the limit, or as its default (50 Messages, 50 Entities, 250 nodes) when none is sent. A full read may have more; one exactly as long as the limit reads as truncated too. `getEntityGraph(int limit)` sends a limit.

The bridge protocol has no cursor, offset or graph limit, so the bridge transport sends none, returns no next cursor and reports `truncated` as false. Its requests are unchanged.

## Considered options

- **An iterator over all pages.** It would read every page of a large workspace on one call, and Java has no asynchronous iterator that `CompletableFuture` callers share. A caller loops on the cursor or the offset.
- **A nullable `Boolean truncated` that is null on the bridge.** The record would carry a value that callers must unwrap on every read, for a transport that has no limit to report.

This amends [ADR 0017](0017-expose-bounded-history-in-service-order.md), which deferred cursors and offsets until the hosted contract had them, and [ADR 0015](0015-distinguish-missing-read-results-from-empty-memory.md) for the list results it names.
