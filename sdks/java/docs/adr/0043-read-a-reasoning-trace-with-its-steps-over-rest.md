---
status: accepted
---

# Read a reasoning trace with its steps over REST

NAMS has `GET /v1/reasoning/traces/{traceId}`, which returns a trace with its steps in step order, each with its Tool Calls in time order. Over REST, `getTraceWithSteps` sends it, where [ADR 0029](0029-group-operations-into-the-namespaces-of-the-other-sdks.md) had it fail with `NotSupportedException`. The bridge still posts `get_trace_with_steps`.

A trace that the service does not find is a 404, and the TCK bridge protocol answers `get_trace_with_steps` for a missing trace with null, so over REST a 404 completes the future with an empty `Optional`, as the bridge does, and the call is not logged as a failure. Any other failure fails it as before.

The trace and its steps carry every field that the pinned spec declares, where [ADR 0037](0037-start-a-reasoning-trace-over-rest.md) left the user, metadata, metrics, error kind and score unread. `ReasoningTrace` gains `userId`, `errorKind`, `metrics`, `metadata`, `score` and `updatedAt`, and `ReasoningStep` gains `sessionId`, `metadata` and `createdAt`; every trace operation reads them through the shared trace mapping. They are null or empty on the bridge, whose protocol has no such fields. A step's `reasoning`, `actionTaken` and `result` are its `thought`, `action` and `observation`, and its Conversation is its Session, as the trace's is. `metrics` and `metadata` are the caller's data: they keep their keys and the order the service sent them in, as immutable maps that are empty when absent. A record pattern over `ReasoningTrace` or `ReasoningStep` needs the new components.

A Tool Call keeps its input and output as the opaque text the service stores ([ADR 0010](0010-keep-tool-call-payloads-opaque.md)). Every REST read of a Tool Call now also reads its `error`, which the pinned spec declares for each of them.
