---
status: accepted
---

# Clear the whole workspace over REST

NAMS has `DELETE /v1/memory/all`, which deletes all memory of the workspace, for every user: Conversations and their messages, reasoning traces, steps and tool calls, entities with their aliases, relationships and feedback, and skills. The ontology, settings, members and API keys stay. Over REST, `clearAllData` sends it, where [ADR 0029](0029-group-operations-into-the-namespaces-of-the-other-sdks.md) had it complete without a request because the service had no workspace-wide delete. The bridge still posts `clear_all_data`.

NAMS deletes in batches and answers `incomplete` when the call runs out of time; a repeated call continues the deletion. `clearAllData` sends the call again until NAMS answers `deleted`, and completes with null, so its signature and meaning are the same on both transports and in the other five SDKs: when its future completes, the workspace's memory is gone. `deleteUserMemory` returns whether its deletion is complete and leaves the repeat to the caller; `clearAllData` reports no counts. Each call is one REST operation under the retry rules of [ADR 0030](0030-type-rest-failures-and-retry-refusals.md). A cancel of the future cancels the call in flight and sends no further call.
