---
status: accepted
---

# Group the operations into the namespaces of the other SDKs

> Amended by [ADR 0034](0034-manage-api-keys-on-rest-only.md): the API-key operations and `refreshAccessToken` fail with `NotSupportedException` on the bridge, as `deleteUserMemory` does, `createApiKey` sends a category, and `rotateApiKey` is added.

> Amended by [ADR 0035](0035-clear-the-whole-workspace-over-rest.md): on REST, `clearAllData` sends `DELETE /memory/all` until the service answers `deleted`.

> Amended by [ADR 0037](0037-start-a-reasoning-trace-over-rest.md): on REST, `startTrace` sends `POST /reasoning/traces`.

> Amended by [ADR 0039](0039-read-tool-statistics-over-rest.md): on REST, `getToolStats` sends `GET /reasoning/tools/stats`.

> Amended by [ADR 0040](0040-merge-duplicate-entities-over-rest.md): on REST, `mergeDuplicateEntities` sends the merge, and a PUT that sets the canonical name.

> Amended by [ADR 0041](0041-add-a-reasoning-step-over-rest.md): on REST, `addStep` sends `POST /reasoning/steps` with the trace, and refuses a step without a thought or an action.

> Amended by [ADR 0042](0042-complete-a-reasoning-trace-over-rest.md): on REST, `completeTrace` sends `POST /reasoning/traces/{traceId}/complete`.

> Amended by [ADR 0043](0043-read-a-reasoning-trace-with-its-steps-over-rest.md): on REST, `getTraceWithSteps` sends `GET /reasoning/traces/{traceId}`, and a 404 is an empty `Optional`.

> Amended by [ADR 0044](0044-list-reasoning-traces-over-rest-one-page-at-a-time.md): on REST, `listTraces` sends `GET /reasoning/traces`, and it returns one page of traces with an offset to read the next.

> Amended by [ADR 0045](0045-find-similar-reasoning-traces-over-rest.md): on REST, `getSimilarTraces` sends `POST /reasoning/traces/similar`.

> Amended by [ADR 0048](0048-manage-ontologies-over-rest.md): `ontology()` is a further namespace, on REST only.

> Amended by [ADR 0049](0049-manage-skills-on-rest-only-as-nams-returns-them.md): a sixth namespace, `skills()`, is REST only.

> Amended by [ADR 0050](0050-scope-each-operation-to-one-user.md): the operations whose NAMS route takes a user take a user ID in every overload, which fails with `NotSupportedException` on the bridge but on `createConversation`, and the other five SDKs gain `deleteUserMemory`.

> Amended by [ADR 0051](0051-carry-the-reasoning-parts-that-only-nams-takes-and-search-steps-over-rest.md): on REST, `searchSteps` sends `POST /reasoning/steps/search` and `linkTraceToMessage` sends `PUT /reasoning/traces/{traceId}/message`; both fail with `NotSupportedException` on the bridge.

> Amended by [ADR 0052](0052-administer-workspaces-on-rest-only-with-a-user-token.md): `workspace()` is a further namespace, on REST only.

> Amended by [ADR 0053](0053-refuse-on-the-bridge-the-paging-and-filter-options-that-only-nams-takes.md): on the bridge, a type on `searchEntities` or `getEntityByName` fails with `NotSupportedException` without a request.

> Amended by [ADR 0055](0055-read-related-entities-over-rest-with-their-hop-counts.md): on REST, `getRelatedEntities` sends `GET /entities/{id}/related`, and it returns the related Entities with their hop counts and `truncated`.

> Amended by [ADR 0056](0056-add-entities-and-relationships-in-bulk-and-expand-the-graph-over-rest.md): `longTerm()` gains `bulkAddEntities`, `bulkAddRelationships` and `expandGraph`, on REST only, and `addEntity` sends an Entity's properties.

> Amended by [ADR 0057](0057-work-the-entity-resolution-review-queue-over-rest.md): a seventh namespace, `reviews()`, is REST only.

> Amended by [ADR 0060](0060-page-entities-by-cursor-filter-the-graph-and-count-entities-over-rest.md): `longTerm()` gains `countEntities`, on REST only, `listEntities` returns one page by cursor, and `getEntityGraph` takes a `GetEntityGraph`.

The TypeScript, Go, C#, Python, and R clients share one set of methods in five namespaces: short-term, long-term, and reasoning memory, the Cypher query console, and API-key management, with `connect`, `close`, and `clearAllData` on the client. The Java client now has the same methods in the same namespaces, so a method, its Bridge Method, and its REST route can be compared across the six SDKs by name. This amends [ADR 0002](0002-domain-oriented-java-memory-client.md), [ADR 0017](0017-expose-bounded-history-in-service-order.md), [ADR 0022](0022-organize-packages-around-memory-operations.md), and [ADR 0028](0028-speak-the-tck-bridge-protocol-as-a-second-transport.md).

`MemoryClient` returns each namespace from an accessor: `shortTerm()` gives `conversation.ShortTermMemory`, `longTerm()` gives `entity.LongTermMemory`, `reasoning()` gives `reasoning.ReasoningMemory`, `query()` gives `query.QueryConsole`, and `auth()` gives `auth.AuthClient`. Each namespace is an interface in the package that owns its types, so the entity package also owns relationships, the graph, preferences, and facts. The client keeps `deleteUserMemory`, which only Java has. Method names are those of the TypeScript client; arguments are Java values: UUIDs for Conversation, Message, Entity, trace, and step identities, request records such as `MessageSearch`, and overloads where the other SDKs have optional arguments. The flat operations are gone without deprecated aliases: nothing has been published under `com.neo4jlabs:neo4j-nams`. Where an operation already existed, it took the shared name: `getConversation` became `getConversationMetadata`, `addMessages` `bulkAddMessages`, `context` `getContext`, `trace` `getTraceByConversation`, and `explainReasoningStep` `explainStep`.

The live `Conversation` and `AgentStep` handles of ADR 0002 stay, and their methods call the namespaces. The hosted service's step, trace, and explanation types are named as in the other SDKs: `AgentStep`, `ConversationTrace`, and `AgentStepExplanation`. `ReasoningTrace` and `ReasoningStep` are now the TCK's trace and step records, which have their own identities and belong to a Session rather than to a Conversation. `shortTerm().getConversation` returns a `ConversationHistory`: the Conversation and its Messages, oldest first. The handle's `messages()` reads through it and still returns the newest first.

On the bridge, every method posts its Bridge Method with the body that the TypeScript and Go bridge transports send. The operations that ADR 0028 failed with `NotSupportedException` on the bridge, such as `createConversation` and `getContext`, now post their Platinum Bridge Methods. `deleteConversation` still posts `clear_session`, as ADR 0028 decided, and so does `clearSession`. Only `deleteUserMemory` has no Bridge Method and still fails without a request.

On REST, each method does what the TypeScript REST transport does, except where this ADR says otherwise: the same route and body where it maps one, `NotSupportedException` where it has none, and no request where it is a no-op, as `clearAllData` is. `getConversation` sends no limit when none is given, so the service default of 50 still applies, and `listConversations` and `listSessions` send one request, as ADR 0017 decided; they do not follow `next_cursor`. `searchMessages` without a session searches every Conversation through `POST /messages/search`, the spec's route; the TypeScript REST transport fails it instead. The hosted service takes no threshold, so on REST the client drops each result scored below it, and on the bridge the threshold is sent. `addRelationship` sends its properties on both transports, and `mergeDuplicateEntities` sends its canonical name on the bridge. Where a TypeScript request does not match the pinned spec, the Java request follows the spec, and the contract tests check it: `listApiKeys` and `revealApiKey` send no `workspace_id`, `createApiKey` sends no `scopes`, and `refreshAccessToken` sends `refresh_token` and reads `token`. Response fields are read under the names that the spec and the service use, such as `sourceId` on graph edges and `createdAt` on mentions.

`updateEntity` and `setEntityFeedback` map to PUT routes, and `HttpCall` sends only GET, POST, and DELETE. Adding PUT would change the published transport SPI, and the LangChain4j HTTP client has no PUT to send it with, so that is left to its own decision. Until then both methods fail on REST with `NotSupportedException` without a request; on the bridge they post their Bridge Methods.

Message metadata stays `Map<String, String>`, as the six SDKs decided together in the repository's [ADR-0002](../../../../docs/adr/0002-metadata-holds-strings-only.md). A value that is not a string is still refused on writes, and the conformance server reports it as a Client Gap. The bridge transport reads such a value as its JSON text, so `searchMessages` reads the similarity that the TCK reference bridge adds to each result's metadata as a number.
