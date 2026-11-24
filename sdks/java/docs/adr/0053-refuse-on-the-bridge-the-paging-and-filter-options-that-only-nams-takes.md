---
status: accepted
---

# Refuse on the bridge the paging and filter options that only NAMS takes

> Amended by [ADR 0060](0060-page-entities-by-cursor-filter-the-graph-and-count-entities-over-rest.md): the sort, order, cursor and creation times of `ListEntities`, and the limit, type and creation times of `GetEntityGraph`, fail the same way.

The TCK bridge protocol has no cursor, no offset and no graph limit, and its `search_entities` and `get_entity_by_name` take no type. [ADR 0036](0036-page-conversations-and-cypher-rows-and-flag-cut-off-reads.md) and [ADR 0044](0044-list-reasoning-traces-over-rest-one-page-at-a-time.md) had the bridge transport leave the cursor of `listConversations`, the offset of `listTraces` and of `cypher`, and the limit of `getEntityGraph(int, String)` out of the request, and since [ADR 0029](0029-group-operations-into-the-namespaces-of-the-other-sdks.md) `searchEntities` and `getEntityByName` post their type, which the bridge protocol has no field for. Either way the caller got a result that the option did not shape, and could not tell.

The bridge transport now fails each of these with `NotSupportedException`, before any request, as [ADR 0051](0051-carry-the-reasoning-parts-that-only-nams-takes-and-search-steps-over-rest.md) does for the reasoning parts that only NAMS takes, with the message `<operation> takes no <option> on the bridge transport: it is REST-only`:

- the cursor of `ListConversations`, which reads a blank cursor as none;
- the offset of `ListTraces`, 0 included, since a null offset is the call without one;
- an offset above 0 on `cypher`: the overloads without an offset pass 0, which REST does not send either;
- the limit of `getEntityGraph(int, String)`, since `getEntityGraph(String)` is the call without one;
- the type of `EntitySearch` and of `EntityLookup`.

A blank user ID still throws first, and a user ID fails as [ADR 0050](0050-scope-each-operation-to-one-user.md) has it. The REST transport sends each option as before. The other five SDKs refuse the same options on their bridge transports.

This amends ADR 0029, ADR 0036 and ADR 0044.

## Considered options

- **Leave them out, as before.** A caller that pages over the bridge reads the first page again on every call without knowing it, and a search for one type returns Entities of every type.
- **Refuse an offset of 0 on `cypher` too.** Every Cypher query on the bridge would fail, since the overloads without an offset pass 0.
