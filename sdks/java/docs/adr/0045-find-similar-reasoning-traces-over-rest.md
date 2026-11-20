---
status: accepted
---

# Find similar reasoning traces over REST

> Amended by [ADR 0050](0050-scope-each-operation-to-one-user.md): `getSimilarTraces(task, limit, successOnly, userId)` sends the user as `userId`, and is the only overload; `conversationId` and `minScore` are still not sent.
> Amended by [ADR 0051](0051-carry-the-reasoning-parts-that-only-nams-takes-and-search-steps-over-rest.md): `getSimilarTraces` takes a `TraceSearch`, whose minimum score and Session REST sends as `minScore` and `conversationId` and the bridge refuses, and `getSimilarTraces(task, limit, successOnly, userId)` delegates to it.

NAMS has `POST /v1/reasoning/traces/similar`, which returns the Reasoning Traces whose task is like a query, each with its Reasoning Steps and their Tool Calls. Over REST, `getSimilarTraces(task, limit, successOnly)` sends it, where [ADR 0029](0029-group-operations-into-the-namespaces-of-the-other-sdks.md) had it fail with `NotSupportedException`. The bridge still posts `get_similar_traces`.

The service names the task `query`, and refuses a field that the route does not declare, so the body holds only `query`, `limit` and `successOnly`. The route also takes `userId`, `conversationId` and `minScore`, and `getSimilarTraces` has no argument for any of them, so none is sent; the TCK bridge protocol's `get_similar_traces` takes only the task, the limit and the success filter. The service takes a limit of 1 to 20 and refuses another with `invalid_limit`, which the client raises as `InvalidLimitException`.

Each Reasoning Trace is read as `startTrace` reads one ([ADR 0037](0037-start-a-reasoning-trace-over-rest.md)), with its Reasoning Steps: a step's reasoning, action taken and result are its thought, action and observation, and its Tool Calls are read as the Conversation Trace reads them. The service sends a Tool Call's output only with the trace itself, so a Tool Call from a search has none, and it sends no step id with a Tool Call, so its `stepId` is null. The service also sends each trace's similarity score and the kind of search it ran, vector or text, which `ReasoningTrace` and the list have no place for and the client does not read.
