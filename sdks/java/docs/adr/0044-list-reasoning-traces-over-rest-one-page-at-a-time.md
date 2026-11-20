---
status: accepted
---

# List reasoning traces over REST, one page at a time

> Amended by [ADR 0050](0050-scope-each-operation-to-one-user.md): `ListTraces` also takes a user ID, sent as `userId`, in its only constructor, and `listTraces()` is removed. On the bridge a user ID fails with `NotSupportedException` without a request.

> Amended by [ADR 0053](0053-refuse-on-the-bridge-the-paging-and-filter-options-that-only-nams-takes.md): on the bridge, an offset fails with `NotSupportedException` without a request, where the bridge transport left it out.

NAMS has `GET /v1/reasoning/traces`, which lists the workspace's Reasoning Traces, newest first, each with its Reasoning Steps in step order and their Tool Calls in time order. It leaves out each Tool Call's output, which `GET /v1/reasoning/traces/{traceId}` carries. Over REST, `listTraces` sends it, where [ADR 0029](0029-group-operations-into-the-namespaces-of-the-other-sdks.md) had it fail with `NotSupportedException`. The bridge still posts `list_traces`.

NAMS pages the list by offset: it returns `limit` Reasoning Traces from `offset`, 20 when no limit is sent and 1 to 100 when one is, and `hasMore`, with no cursor. `listTraces` now returns a `TracePage` of the Reasoning Traces and `hasMore`, one page per call, as [ADR 0036](0036-page-conversations-and-cypher-rows-and-flag-cut-off-reads.md) does for Conversations and Cypher rows; the client never reads the next page itself. `ListTraces` gains an `offset` component, and its `limit` is an `Integer` that is not sent when null, where it was an `int` that defaulted to 100. A limit outside 1 to 100 goes to the service, which refuses it; the client does not clamp it. The Session goes as `conversationId`, and each Reasoning Trace is read through the trace mapping of [ADR 0043](0043-read-a-reasoning-trace-with-its-steps-over-rest.md), so a listed Tool Call has no output.

The bridge protocol's `list_traces` takes a Session and a limit and returns the Reasoning Traces alone. The bridge transport sends no offset, as it sends no cursor or Cypher offset, and reports `hasMore` as false. It sends no limit when none is given, where it sent 100, and the bridge applies its own default.

A record pattern over `ListTraces` needs the new component, and code that read the result of `listTraces` as a `List` reads the page's `traces()`.

## Considered options

- **A list of Reasoning Traces, as before.** It drops `hasMore`, so a caller cannot tell the last page from a full one.
- **A default limit of 100, the service's maximum.** It sends a page size that the caller did not choose, where the service has a default of its own.
- **A nullable `Boolean hasMore` that is null on the bridge.** As for `truncated` in ADR 0036, every caller would unwrap it for a transport that has no page to report.
