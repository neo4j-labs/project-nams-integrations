---
status: accepted
---

# Expose bounded recent history in service order

> Amended by [ADR 0029](0029-group-operations-into-the-namespaces-of-the-other-sdks.md): `shortTerm().getConversation` returns the same Messages oldest first; the handle's `messages()` reads through it and stays newest first. The limits and the single list request below are unchanged, and `listSessions` follows them too.

> Amended by [ADR 0036](0036-page-conversations-and-cypher-rows-and-flag-cut-off-reads.md): `listConversations` returns one page with the cursor of the next, and a history read reports `truncated` when it is as long as its limit.

> Amended by [ADR 0028](0028-speak-the-tck-bridge-protocol-as-a-second-transport.md): on the bridge transport, both reads reverse the bridge's insertion order into newest first, `messages()` lets the bridge choose its default limit, and the bridge chooses which messages a limit keeps. The TCK reference bridge keeps the oldest.

The consumer needs recent messages for restoration and previews, so `Conversation.messages(int limit)` sends one request for 1–200 messages and rejects out-of-range values synchronously with `IllegalArgumentException`; the existing `messages()` sends no limit and retains the documented service default of 50. Both return immutable snapshots in the service's documented newest-first order, preserving UUIDs, roles, content, and repeated messages without sorting, reversing, or deduplicating. `listConversations` likewise returns one service-selected result set using the supplied limit; automatic pagination and public cursor or offset types remain deferred until the hosted contract supports them.

Applications own chronological conversion, local model windows, title and preview formatting, and eviction. A bounded read does not trim or replace remote history, and a client-side timestamp sort cannot repair an unspecified service tie order or select recently active conversations omitted by the server. The equal-timestamp message ordering and latest-activity conversation selection requested in S1–S2 remain service-verification questions, not guarantees established by this ADR; the message limit range and default are prose-only contract constraints that schema validation cannot detect drifting.

Complements [ADR 0013](0013-validate-traffic-against-published-openapi.md) and [ADR 0015](0015-distinguish-missing-read-results-from-empty-memory.md).
