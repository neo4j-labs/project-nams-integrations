---
status: accepted
---

# Complete a reasoning trace over REST

> Amended by [ADR 0051](0051-carry-the-reasoning-parts-that-only-nams-takes-and-search-steps-over-rest.md): `TraceCompletion` carries an error kind, metrics and related Entities, which REST sends and the bridge refuses.

NAMS has `POST /v1/reasoning/traces/{traceId}/complete`, which records how a Reasoning Trace ended and stamps its completion time. Over REST, `completeTrace` sends it, where [ADR 0029](0029-group-operations-into-the-namespaces-of-the-other-sdks.md) had it fail with `NotSupportedException`. The bridge still posts `complete_trace`.

The body holds the outcome and success of the `TraceCompletion`, and leaves out each that is null. The service leaves an omitted field unchanged and marks the trace complete even when the body is empty, so `completeTrace(traceId)` completes the trace without an outcome. The route also takes an error kind, metrics and the Entities that the run touched; `TraceCompletion` has no component for any of them, so none is sent, and the TCK bridge protocol's `complete_trace` takes only the outcome and success.

The service answers with the trace, as it does for `startTrace` ([ADR 0037](0037-start-a-reasoning-trace-over-rest.md)), and the client reads it the same way: the trace has no Reasoning Steps, and the error kind and metrics that the service may return are not read.
