---
status: accepted
---

# Carry the reasoning parts that only NAMS takes, and search steps over REST

NAMS takes more on its reasoning routes than the TCK bridge protocol carries. `POST /v1/reasoning/traces` takes the trace's metadata and the message that started it; `POST /v1/reasoning/steps` takes the Reasoning Trace to record the step under and the step's metadata; `POST /v1/reasoning/tool-calls` takes the message that triggered the call and the Entities it touched; `POST /v1/reasoning/traces/{traceId}/complete` takes an error kind, metrics and the Entities the run touched; and `POST /v1/reasoning/traces/similar` takes a minimum score and a Conversation. It also has two operations that the bridge protocol has no method for: `POST /v1/reasoning/steps/search` and `PUT /v1/reasoning/traces/{traceId}/message`. [ADR 0042](0042-complete-a-reasoning-trace-over-rest.md) and [ADR 0045](0045-find-similar-reasoning-traces-over-rest.md) left these parts unsent, because the client had no place for them.

Each part goes into the request record of its operation, as a new component, and the record keeps its earlier constructors: `NewAgentStep`, `NewToolCall` (with builder methods) and `TraceCompletion`. `startTrace` and `getSimilarTraces` took their arguments one by one, so each gains a request record, `NewReasoningTrace` and `TraceSearch`, and the earlier overloads that [ADR 0050](0050-scope-each-operation-to-one-user.md) keeps, `startTrace(UUID, String)` and `getSimilarTraces(task, limit, successOnly, userId)`, become default methods that delegate to the new ones. `TraceSearch` names the Conversation its Session, as `ListTraces` does. `TraceSearch` and `StepSearch` carry a user ID, since their routes take one, and as ADR 0050 has it, each of their constructors takes it and a blank one throws `IllegalArgumentException`. A part that is not given is not sent: null, an empty map or an empty list.

The metrics are numbers, as the service stores them and as `ReasoningTrace` reads them back. JSON has no NaN or infinity, so `TraceCompletion` throws `IllegalArgumentException` for a metric that is null, NaN or infinite, before any request.

`reasoning().searchSteps(StepSearch)` sends the step search, with the user ID as `userId` when there is one, and returns each match as a `StepMatch`: the Reasoning Step, read by the same mapping as a trace's steps, with the match's score and its trace's task, outcome and success beside it. The service also names the kind of search it ran, vector or text, which the client does not read: a match without a score is a text match. `reasoning().linkTraceToMessage(traceId, messageId)` sends the link and returns nothing, since the service's answer declares no fields.

`recordStep` with a Reasoning Trace returns an `AgentStep` that carries the trace and its place in it, `traceId()` and `stepNumber()`, which `listSteps` and `getTraceByConversation` also read, as the service declares both there.

The bridge protocol has no field for any of these parts, so the bridge transport fails with `NotSupportedException`, before any request, when one is given, rather than leave it out. `searchSteps` and `linkTraceToMessage` fail the same way on the bridge, as other REST-only operations do ([ADR 0034](0034-manage-api-keys-on-rest-only.md)).

This amends [ADR 0029](0029-group-operations-into-the-namespaces-of-the-other-sdks.md), [ADR 0037](0037-start-a-reasoning-trace-over-rest.md), [ADR 0042](0042-complete-a-reasoning-trace-over-rest.md) and [ADR 0045](0045-find-similar-reasoning-traces-over-rest.md).
