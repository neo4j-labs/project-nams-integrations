---
status: accepted
---

# Add a reasoning step over REST

NAMS has `POST /v1/reasoning/steps`, which `recordStep` already sends for an Agent Step of a Conversation. With a `traceId`, the service adds the step to that trace at the next step number, takes the trace's Conversation as the step's, and answers with the step, its `traceId` and its `stepNumber`. Over REST, `addStep` sends it, where [ADR 0029](0029-group-operations-into-the-namespaces-of-the-other-sdks.md) had it fail with `NotSupportedException`. The bridge still posts `add_step`.

The body holds the trace as `traceId`, the thought as `reasoning`, the action as `actionTaken` and the observation as `result`, and the answer is read back the same way, with no Tool Calls. The service refuses a step without `reasoning` or `actionTaken`, or with either empty, while `NewReasoningStep` leaves each part optional, as the TCK bridge protocol's `add_step` does. Over REST, `addStep` therefore throws `IllegalArgumentException` before any request when the thought or the action is null or empty, as [ADR 0017](0017-expose-bounded-history-in-service-order.md) has an out-of-range limit refused, and the bridge sends the step as it is. The other five SDKs refuse it the same way, each with its own validation error.

The observation is the `result` of the answer as it is, and null when the answer has none or a null one. The route also takes `conversationId` and `metadata`, and `addStep` has no argument for either, so neither is sent.

The coverage manifest names one method per operation, and names `recordStep` for this one, so `addStep` has its own `PinnedContractTest` test beside the manifest's cases.
