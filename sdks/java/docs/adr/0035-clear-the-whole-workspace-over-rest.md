---
status: accepted
---

# Clear the whole workspace over REST

> Amended by [ADR 0050](0050-scope-each-operation-to-one-user.md): `deleteUserMemory` also sends its call again until NAMS answers `deleted`, and returns the counts added up.

NAMS has `DELETE /v1/memory/all`, which deletes all memory of the workspace, for every user: Conversations and their messages, reasoning traces, steps and tool calls, entities with their aliases, relationships and feedback, and skills. The ontology, settings, members and API keys stay. Over REST, `clearAllData` sends it, where [ADR 0029](0029-group-operations-into-the-namespaces-of-the-other-sdks.md) had it complete without a request because the service had no workspace-wide delete. The bridge still posts `clear_all_data`.

NAMS deletes in batches and answers `incomplete` when the call runs out of time; a repeated call continues the deletion. `clearAllData` sends the call again until NAMS answers `deleted`, and completes with null, so its signature and meaning are the same on both transports and in the other five SDKs: when its future completes, the workspace's memory is gone. `deleteUserMemory` returns whether its deletion is complete and leaves the repeat to the caller; `clearAllData` reports no counts. Each call is one REST operation under the retry rules of [ADR 0030](0030-type-rest-failures-and-retry-refusals.md). A cancel of the future cancels the call in flight and sends no further call.

The service starts delete batches for 30 seconds and answers within its 55-second request deadline, so one call can take up to about a minute. The other five SDKs give this request a timeout of 60 seconds, or their client timeout when that is longer. The Java client sets no request timeout of its own: the HTTP client, the default JDK client or one the application supplies, keeps its own timeouts, as [ADR 0024](0024-reuse-application-http-clients.md) decides, so an application client whose request timeout is below 60 seconds fails this call on a large workspace.
