---
status: accepted
---

# Start a reasoning trace over REST

> Amended by [ADR 0043](0043-read-a-reasoning-trace-with-its-steps-over-rest.md): the trace's user, metadata, metrics, error kind, score and update time are read.

> Amended by [ADR 0051](0051-carry-the-reasoning-parts-that-only-nams-takes-and-search-steps-over-rest.md): `startTrace` takes a `NewReasoningTrace`, whose metadata and triggering message REST sends and the bridge refuses.

NAMS has `POST /v1/reasoning/traces`, which starts a trace for a task under a Conversation. Over REST, `startTrace` sends it, where [ADR 0029](0029-group-operations-into-the-namespaces-of-the-other-sdks.md) had it fail with `NotSupportedException`, as the TypeScript REST transport did. The bridge still posts `start_trace`.

The TCK trace belongs to a Session, and a Session is a Conversation on REST, as it is for the short-term operations, so the session goes to the service as `conversationId`, and the trace's `conversationId` is read back as its `sessionId`. The service refuses a field that the route does not declare, so the body holds only `conversationId` and `task`. The route also takes `metadata` and `triggeredByMessageId`, and `startTrace` has no argument for either, so neither is sent; the TCK bridge protocol's `start_trace` takes only the session and the task.

The service answers with the trace, which carries no steps: its `steps()` is empty, and its outcome, success and completion time are null until the trace is completed. The trace also carries the Conversation's user, metadata, metrics, an error kind and a score, which `ReasoningTrace` has no component for and the client does not read.
