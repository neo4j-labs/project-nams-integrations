# Changelog

All notable changes to `@neo4j-labs/nams` will be documented in
this file. The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/)
and this project follows [Semantic Versioning](https://semver.org).

This is a Neo4j Labs project under Beta status — breaking changes may
appear in minor versions with a callout in this file.

## [Unreleased]

### Breaking

- **`longTerm.expandGraph` returns typed nodes and edges, and the
  truncation.** A node is an `ExpandedNode` (`id`, `labels`, and its
  `properties` as NAMS stores them); an edge is an `ExpandedEdge` with
  `sourceId` and `targetId`, where it held NAMS's fields under snake_case
  keys (`source_id`). `ExpandedGraph` adds `truncated`, `total` and `shown`:
  NAMS returns 200 new neighbours at most. The Strands `entity_graph` tool
  now reads each edge's endpoints, which it read as empty and so dropped
  every edge, and reports a neighbourhood that NAMS cut off. _Code:_
  `long-term/index.ts`, `integrations/strands/store-tools.ts`.

- **`longTerm.getRelatedEntities` returns a `RelatedEntityList`**, not an
  `Entity[]`: `{ entities, truncated? }`, each entity a `RelatedEntity` with
  its `hops`. On the bridge transport `truncated` and `hops` are absent, and
  a `limit` fails with `NotSupportedError` before any request. _Code:_
  `long-term/index.ts`, `transport/rest-routes.ts`, `transport/bridge.ts`.

- **The Skills methods return typed results**, with the fields that the
  pinned spec now declares for each response and NAMS's names for them:
  `SkillCapabilities`, `GenerateSkillResult`, `SkillRun`, `SkillDetail`,
  `ReviewSkillResult`, `PublishSkillResult`, `DeleteSkillResult`,
  `PublishedSkills`, `SkillVerification`, `SkillProvenance`,
  `SkillDriftReport` and `SkillGovernance`. A field that NAMS sends as null is
  left out. `skills.list` returns the `SkillSummary` array, not
  `{ skills }`, and `PublishedSkills` names the manifest's `$schema`
  `schema`. `SkillsResponse` is removed. _Code:_ `skills/index.ts`,
  `transport/rest-routes.ts`.
- **`OntologyVersion.semverTag` is removed.** NAMS never sent it, and its
  spec no longer declares it.
- **`DatabaseConnection.expiresAt` and `DatabaseConfig.connections.ro` are
  removed.** NAMS never sent them, and its spec no longer declares them.
- **`WorkspaceMember.role` is optional.** NAMS sends no role for a membership
  stored without one.

- **A user on the bridge transport fails with `NotSupportedError`**, before
  any request, on every method but `shortTerm.createConversation`: the TCK
  bridge protocol gives no other method a user. `shortTerm.listConversations`
  and the long-term methods that took a `userId` sent it to the bridge, which
  ignored it. _Code:_ `transport/bridge.ts`.
- **The paging and filter options that only NAMS takes fail with
  `NotSupportedError` on the bridge transport**, before any request, where
  the bridge sent them: `cursor` on `shortTerm.listConversations`, `type` on
  `longTerm.searchEntities` and `longTerm.getEntityByName`, `limit` on
  `longTerm.getEntityGraph`, `offset` on `reasoning.listTraces` and `offset`
  on `query.cypher`. The TCK bridge protocol has no field for them. A
  LangChain `Neo4jEntityRetriever` built with a `type` fails the same way on
  the bridge. `longTerm.expandGraph`, which the TCK bridge protocol has no
  method for, fails the same way, where the bridge sent it. The REST
  transport sends them as before. _Code:_
  `transport/bridge.ts`.
- **The Strands `Neo4jMemoryStore` needs the REST transport.** It finds its
  sink by listing conversations with a user, which the bridge transport now
  refuses with `NotSupportedError`. Over the bridge it listed every user's
  conversations, since the bridge ignored the user.
- **A blank `userId`, empty or whitespace only, fails with
  `ValidationError`**, before any request, on both transports. NAMS reads an
  empty user as none, so a read would cover every user's memory.
  `shortTerm.createConversation` is unchanged. _Code:_ `user-id.ts`.
- **The package is now `@neo4j-labs/nams`.** It was published as
  `@neo4j-labs/agent-memory` up to 0.6.0. Every subpath export keeps its
  path under the new name, for example `@neo4j-labs/nams/integrations/mastra`.
  The default `User-Agent` header starts with `@neo4j-labs/nams/`.
- **The `@neo4j-labs/nams/mcp` and `@neo4j-labs/nams/mcp/register` subpaths
  are removed.** They gave an application's own LLM a copy of 12 memory tools
  (`createMemoryTools`, `handleMemoryToolCall`, `registerMemoryTools`, and the
  helpers and types around them), with inputs that differ from the hosted
  tools. Connect agents to the hosted NAMS MCP server at
  `https://memory.neo4jlabs.com/mcp` instead. `@modelcontextprotocol/sdk` and
  `zod` are no longer peer dependencies, and `examples/mcp` is removed.
- **`shortTerm.listConversations` returns one page**, as
  `{ conversations, nextCursor }`. Pass `nextCursor` as the `cursor` option to
  read the next page; it is absent on the last one. Without a `limit` the page
  holds NAMS's default of 50, and a `limit` above 200 fails with
  `InvalidLimitError`. On REST the call no longer follows the cursor itself.
- **`reasoning.listTraces` returns one page**, as `{ traces, hasMore }`, and
  takes an `offset`. It sends no `limit` unless you pass one, where it sent
  100: on REST the page holds NAMS's default of 20, and NAMS refuses a
  `limit` outside 1 to 100 with a 400. NAMS pages by offset, with no cursor:
  read the next page from `offset` plus the traces read while `hasMore` is
  true. The bridge transport returns the traces alone, with no `hasMore`.
  _Code:_ `reasoning/index.ts`, `types.ts`.
- **`longTerm.listEntities` returns one `EntityPage`, `{ entities,
  nextCursor? }`.** NAMS returns at most `limit` entities (50 by default, 200
  at most); pass `nextCursor` as `cursor` to read the next page. NAMS sets it
  whenever the page is full, so the page after a full last one is empty. The
  bridge transport returns the entities alone. _Code:_ `long-term/index.ts`,
  `transport/rest-routes.ts`, `types.ts`.
- **REST: `getConversation` without a `limit` returns NAMS's default of 50
  messages.** It asked for 200. `Conversation.truncated` tells when older
  messages may exist. The LangChain chat history and the Strands session
  storage still ask for 200.
- **REST: user data keeps its keys in both directions.** The REST transport
  maps the fields of each operation by the names in the pinned spec, and no
  longer converts every key between snake_case and camelCase. Values pass as
  written: Cypher `params` are sent with their keys, so a query that uses
  `$user_id` gets its parameter, and Cypher `rows` come back with the keys
  that `columns` names (`entityName`, where it was `entity_name`). Tool-call
  `arguments` are sent with their keys. Metadata and properties already kept
  theirs. Cypher `stats` come back as NAMS sends them. _Code:_
  `transport/rest-routes.ts`, `transport/rest.ts`; `transport/casing.ts` is
  removed.
- **`AccessTokenPair.expiresIn` is optional.** NAMS sends no lifetime with a
  refreshed token, so `refreshAccessToken` leaves it `undefined`.
- **Conversation and message metadata holds strings only**, as NAMS stores
  it; NAMS answered 400 to any other value. `AddMessageOptions.metadata`,
  `CreateConversationOptions.metadata`, `BulkMessageInput.metadata`,
  `Message.metadata` and `Conversation.metadata` are `Record<string, string>`.
  A value that is not a string is refused with `ValidationError` before any
  request, on both transports; an `undefined` value is left out. A value that
  is not a string read back, which only the TCK reference bridge sends, is its
  JSON text (`0.87` as `"0.87"`). The Mastra adapter's `MastraThread.metadata`
  and the metadata of `createThread` and `saveMessage` are
  `Record<string, string>` too.
- **`addEntity` reports a merge in `entity.resolution`, not in
  `metadata.nams_resolution`.** When NAMS merges the name onto an existing
  entity, the entity that `addEntity` returns has `resolution` (an
  `EntityResolution`: `outcome` `"merged"`, `mergedInto`, `confidence`), and
  its `metadata` no longer carries `nams_resolution`; the `fallback` flag is
  gone. When the merged entity is gone, its `type` is the type sent, where it
  was lowercased. A merge confidence that is not a number from 0 to 1 rejects
  with `ValidationError`. `resolution` is absent after any other answer, and
  on the bridge transport. _Code:_ `long-term/index.ts`, `types.ts`.
- **API keys follow the NAMS key model.** `createApiKey` takes a required
  `category`, `"workspace"` or `"admin"`, an optional `workspaceId`, which a
  workspace key needs and an admin key must not have, and an optional
  `allowProvision`. It no longer takes `scopes`: NAMS sets a key's scopes
  from its category. `listApiKeys()` and `revealApiKey(keyId)` no longer take
  a workspace ID, which NAMS has no parameter for: the list holds the
  caller's keys of every workspace. On REST, `scopes` is read from the
  comma-separated string that NAMS sends. `ApiKey` gains `category` and
  `revokedAt`, and its `workspaceId` and `createdAt` are optional. The key
  methods fail with `NotSupportedError` on the bridge transport, before any
  request: the TCK bridge protocol has no API-key methods.
- **REST: a tool call carries NAMS's `input` and `output` as they are.**
  `ToolCall` gains `input` and `output`, the text that NAMS stores, and
  `createdAt`. On REST, `arguments` is empty and `result` absent:
  `reasoning.explainStep` and `reasoning.getTraceByConversation` decoded
  `input` into `arguments`, with invented `raw` or `value` keys when it was not
  a JSON object, and put `output` in `result`. The bridge transport still
  fills `arguments` and `result`. _Code:_ `reasoning/index.ts`, `types.ts`,
  `transport/rest-routes.ts`.
- **`auth.refreshAccessToken` fails with `NotSupportedError` on the bridge
  transport, before any request.** The TCK bridge protocol has no refresh
  method, and a bridge answered the `refresh_access_token` that it sent with
  a 404. REST is unchanged. _Code:_ `transport/bridge.ts`.
- **`ontology.clone` is `ontology.cloneTemplate`, and `ontology.import` is
  `ontology.importDocument`**, the names that every SDK can spell: `import`
  is a keyword in Python and Java, and R6 reserves `clone`.
- **`OntologyDiff` maps its sections to types.** `entityTypes` is
  `{ added, removed, modified, renamed }` of `EntityTypeDef`,
  `EntityTypeChange` and `TypeRename`, and `relationships` is
  `{ added, removed }` of `RelationshipDef`, as the pinned spec declares them;
  they were NAMS's snake_case objects passed through. `modeChange` is a
  `ModeChange`, `undefined` when the mode did not change, where it was `null`.
- **`MigrationJob.spec` is a `MigrationSpec`** (`fromVersionId`,
  `toVersionId`, `typeMappings`, `dryRun`, `batchSize`, `dedupByName`), where
  it was NAMS's snake_case object.
- **`OntologyDocument.domain` is optional**, as the pinned spec declares it. A
  document that NAMS sends without one is no longer dropped.
- **`ontology.getActive` returns `ActiveOntology.document` as NAMS sends
  it**, and the field is optional. When the response has no ontology the
  call no longer throws `NotSupportedError`; NAMS answers 500 when it cannot
  bind a default, so a 200 carries one.
- **The ontology methods fail with `NotSupportedError` on the bridge
  transport, before any request.** The TCK bridge protocol has no ontology
  methods; they were sent to the bridge.

### Added

- **REST: `longTerm.countEntities({ userId? })`** returns the number of
  entities in the workspace, or in one user's memory, from
  `GET /v1/entities/count`; an entity merged into another is not counted.
  The bridge transport refuses it with `NotSupportedError` before any
  request. _Code:_ `long-term/index.ts`, `transport/rest-routes.ts`,
  `transport/bridge.ts`.
- **REST: `longTerm.listEntities` takes `sort`, `order`, `cursor`, `from` and
  `to`.** `sort` is an `EntitySort` (`name`, `type`, `confidence`, or
  NAMS's default `updatedAt`), and NAMS lists only the entities that have a
  value for it; `order` is a `SortOrder` (`asc`, or NAMS's default `desc`).
  `from` and `to` are `Date`s, sent as RFC 3339 in UTC, and keep the
  entities created at or after, and at or before, them; an invalid `Date`
  throws `ValidationError` before any request. The bridge transport refuses
  each with `NotSupportedError` before any request. _Code:_
  `long-term/index.ts`, `transport/rest-routes.ts`, `transport/bridge.ts`.
- **REST: `longTerm.getEntityGraph` takes `type`, `from` and `to`**, read as
  `listEntities` reads them; `type: "__other__"` keeps the entities whose
  type the active ontology does not declare. `EntityGraph.truncated` is the
  `truncated` that NAMS sends, where the SDK computed it from the limit. The
  bridge transport refuses each with `NotSupportedError` before any request.
  _Code:_ `long-term/index.ts`, `transport/rest-routes.ts`,
  `transport/bridge.ts`.
- **REST: `longTerm.addRelationship` sends a `confidence`**, an option that
  NAMS stores on the relationship and returns, above 0 and at most 1. NAMS
  takes 1 when it is left out. One of 0 or below or above 1, which NAMS
  refuses with its 400, and NaN or an infinity, which JSON cannot carry,
  throw `ValidationError` before any request. The bridge transport refuses a
  confidence with `NotSupportedError` before any request: the TCK bridge
  protocol's `add_relationship` has no field for it. _Code:_
  `long-term/index.ts`, `transport/rest-routes.ts`, `transport/bridge.ts`.
- **REST: the `reviews` namespace, the entity-resolution review queue.**
  `reviews.list({ status, band, limit, offset })` returns one `ReviewPage`
  of `GET /v1/reviews`: its `ReviewPair`s, and `truncated` when NAMS
  returned as many as the limit (50 when none is given). `reviews.getStats()`
  returns the queue's `ReviewStats`. `reviews.decide(sourceId, targetId,
  action, { mergeInto, resolvedType, skipReason })` confirms, rejects,
  redirects (`merge_into`) or skips one pair and returns a `ReviewDecision`;
  `reviews.reopen(sourceId, targetId)` puts it back in the queue, reversing
  a merge, and returns a `ReopenedReview`. Both compute the pair's `pairId`
  as NAMS does. The bridge transport refuses each with `NotSupportedError`
  before any request. _Code:_ `reviews/index.ts`, `transport/rest-routes.ts`,
  `transport/bridge.ts`.
- **REST: `ontology.listPendingTypes(options?)`** lists the types that
  extraction met and the ontology did not declare, the most often seen first,
  as `PendingType` values (`id`, `label`, `status`, `count`, `versionId`,
  `firstSeenEntityId`, `firstSeenAt`). Without options it reads
  `GET /v1/ontologies/pending-types`, the types met under the workspace's
  active version; with `ontologyId` it reads
  `GET /v1/ontologies/{id}/pending-types`, those met under any version of that
  ontology, and a blank one throws `ValidationError` before any request.
  `status` is the string that NAMS sends: pending, review, rejected or mapped,
  and a status that NAMS adds reads as it is.
- **REST: `ontology.mapPendingType(ontologyId, pendingTypeId, target)`** maps
  a pending type to an entity type that the ontology declares, with
  `POST /v1/ontologies/{id}/pending-types/{ptId}/map`: NAMS stores a new
  revision, with the type's label as an extraction alias of `target`, and
  returns it as an `OntologyVersion`. The revision is not active until
  `ontology.activate` binds it. Both methods are REST only: the bridge
  transport fails with `NotSupportedError` before any request.
- **REST: `longTerm.bulkAddEntities(entities)`** creates up to 100 entities
  with `POST /v1/entities/bulk`, in order, each resolved against those before
  it. Each `NewEntity` takes `name`, `type`, `description`, `properties` and
  its own `userId`. The `BulkEntitiesResult` counts the entities created,
  merged, queued for review and failed, and has one `BulkEntityOutcome` per
  entity sent, by `index`: its `id` and `resolution` (with `mergedInto` or
  `duplicateOf`), or the `error` that NAMS reports for an entity it did not
  write. NAMS writes the others and answers 200, so a failed entity is not an
  error. A longer or empty list fails with NAMS's 400, `BadRequestError`.
- **REST: `longTerm.bulkAddRelationships(relationships)`** creates up to 100
  relationships with `POST /v1/relationships/bulk`. Each `NewRelationship`
  takes `sourceId`, `targetId`, `relationshipType`, `confidence`,
  `properties` and its own `userId`. The `BulkRelationshipsResult` counts the
  relationships created, reasserted and failed, and has one
  `BulkRelationshipOutcome` per relationship sent, with its `id` or its
  `error`. A confidence that `addRelationship` refuses fails the whole call
  with `ValidationError`, before any request.
- **`longTerm.addEntity` takes `properties`**, the entity's typed property
  values, sent to NAMS with their keys as written. A value that is not a
  string fails with `ValidationError`, before any request, in `addEntity` and
  `bulkAddEntities`. On the bridge transport `properties` fails with
  `NotSupportedError`, before any request.
- **`longTerm.expandGraph` takes `depth`**, 1 to 3; NAMS walks 1 hop when it
  is left out, and another value fails with `ValidationError` before any
  request.
- The bulk methods are REST only: the bridge transport fails with
  `NotSupportedError` before any request. A blank `userId` on any item fails
  with `ValidationError`.
- **REST: `longTerm.getRelatedEntities(entityId, options)`** walks the
  relationships between entities from one entity, in both directions, with
  `GET /v1/entities/{id}/related`. It takes `relationshipType`, `depth` (1 to
  3; another is refused with `ValidationError` before any request), `limit`
  and `userId`, and returns the entities nearest first, each with its
  `hops`, and `truncated` when NAMS reached more. An unknown entity, or one
  outside the user's memory, fails with NAMS's 404.
- **REST: `ontology.getVersion(id, revision)`** reads one revision of an
  ontology, with its document, from
  `GET /v1/ontologies/{id}/versions/{revision}`. REST only.
- **`DatabaseSwitch.retry` and `message`.** A switch to a managed database
  that is still starting answers 202 with `retry` and
  `status: "provisioning"`: the workspace is already managed, and
  `workspace.provision` continues the work.
- **`ResolutionConfig.corefMerge` and `vectorOverfetch`**, read from NAMS and
  sent by `workspace.setResolutionConfig`.
- **`workspace.reprovision({ restoreFromArchive })`** restores a snapshot, as
  `provision` does.
- **`reasoning.searchSteps(query, options?)`** sends
  `POST /v1/reasoning/steps/search` and returns the steps like the query as
  `StepMatch` values: each step as a trace returns it, with its `score` and
  its trace's `task`, `outcome` and `success` beside it. NAMS ranks the steps
  by similarity when its embedding service answers, and otherwise matches the
  text of their thought, action and observation. It takes `limit` (1 to 50,
  NAMS's default 10), `successOnly`, `minScore` and `userId`, for only the
  steps of that user's conversations, and sends none it is not given; a blank
  `userId` fails with `ValidationError`. REST only: the bridge transport fails
  with `NotSupportedError` before any request. _Code:_ `reasoning/index.ts`,
  `types.ts`, `transport/rest-routes.ts`, `transport/bridge.ts`.
- **`reasoning.linkTraceToMessage(traceId, messageId)`** sends
  `PUT /v1/reasoning/traces/{traceId}/message`: it records the message that
  started a trace that was started before the message was known. REST only.
  _Code:_ `reasoning/index.ts`, `transport/rest-routes.ts`,
  `transport/bridge.ts`.
- **Traces, steps and tool calls take the fields that only NAMS takes.**
  `startTrace(sessionId, task, options?)` takes `metadata` and
  `triggeredByMessageId`; `RecordStepInput` takes `traceId`, which records the
  step as the trace's next step, and `metadata`; `RecordToolCallOptions` takes
  `messageId` and `touchedEntityIds`; `CompleteTraceOptions` takes
  `errorKind`, `metrics` and `relatedEntityIds`; `GetSimilarTracesOptions`
  takes `minScore` and `sessionId`. Metadata holds strings and metrics finite
  numbers: any other value is refused with `ValidationError` before any
  request. The TCK bridge protocol has no field for any of them, so the bridge
  transport fails with `NotSupportedError`, before any request, when one is
  given. _Code:_ `reasoning/index.ts`, `types.ts`, `metadata.ts`,
  `transport/rest-routes.ts`, `transport/bridge.ts`.
- **`AgentStep` gains `traceId` and `stepNumber`** on REST, from
  `recordStep`, `listSteps` and `getTraceByConversation`, for a step recorded
  under a trace. _Code:_ `types.ts`, `reasoning/index.ts`,
  `transport/rest-routes.ts`.
- **`reasoning.listTraces` works on REST.** It sends
  `GET /v1/reasoning/traces` with the session id as `conversationId`, and
  reads each trace with its steps and their tool calls, as
  `getTraceWithSteps` does; it threw `NotSupportedError` before. NAMS sends
  no tool output in the list, so a listed tool call has no `output`. The
  bridge still sends `list_traces`. _Code:_ `reasoning/index.ts`,
  `transport/rest-routes.ts`.
- **`userId` on every method whose NAMS operation takes it.**
  `longTerm.listEntities`, `getEntityHistory`, `getEntityGraph` and
  `expandGraph`, `shortTerm.searchMessages`, `reasoning.getSimilarTraces` and
  `reasoning.listTraces` gain it; `addEntity`, `searchEntities`,
  `getEntityByName`, `getEntity`, `addRelationship` and
  `shortTerm.listConversations` had it. A read with a user returns only that
  user's memory, so shared entities are left out; a read without one returns
  every user's memory and the shared one, and `Entity.userId` is absent on a
  shared entity. `searchMessages` with a session and a user sends
  `POST /v1/messages/search` with both, since the session's route takes no
  user. An `addEntity` with a user that NAMS merges reads the merged entity in
  that user's memory. REST only. _Code:_ `types.ts`, `long-term/index.ts`,
  `short-term/index.ts`, `reasoning/index.ts`, `transport/rest-routes.ts`.
- **`client.deleteUserMemory(userId)`** deletes one user's memory: the
  conversations created with `userId`, with everything they own, and the
  entities in that user's memory. It sends `DELETE /v1/memory` again while
  NAMS answers `incomplete`, and returns `{ userId, deleted }`, with the counts
  of every call added up. Each call can take up to about a minute, so its
  request times out after 60 seconds, or after the client's `timeout` when
  that is longer. REST only: it fails with `NotSupportedError` on the bridge.
  _Code:_ `client.ts`, `transport/rest-routes.ts`.
- **`shortTerm.getExtractionStatus(conversationId)`** reads where entity
  extraction stands for each of the conversation's messages, oldest first:
  `id`, `role`, `status` (`ExtractionState`: `pending`, `processing`,
  `done`, `error` or `skipped`), `lastRunAt`, `attempts` and `error`, with
  `summary`, the number of messages in each status. It sends
  `GET /v1/conversations/{id}/extraction-status`. The bridge transport fails
  with `NotSupportedError` before any request, since the bridge protocol has
  no such method. _Code:_ `short-term/index.ts`, `transport/rest-routes.ts`,
  `transport/bridge.ts`.
- **`shortTerm.deleteConversation(conversationId, { purge: "extracted" })`**
  also removes what was extracted only from the conversation: its entities
  and their aliases, and the relationships between them. It sends
  `purge=extracted` and returns `{ purged: { entities, relationships,
  aliases } }`, the counts NAMS removed; without `purge` it returns `{}` and
  the entities stay. Only the delete that removes the conversation can purge.
  On the bridge transport, whose `delete_conversation` takes no purge, a purge
  fails with `NotSupportedError` before any request. _Code:_
  `short-term/index.ts`, `transport/rest-routes.ts`, `transport/bridge.ts`.
- **`reasoning.getTraceWithSteps` works on REST.** It sends
  `GET /v1/reasoning/traces/{traceId}` and reads the trace with its steps in
  step order, each with its tool calls in time order; it threw
  `NotSupportedError` before. A trace NAMS does not find (404) is `null`, as
  on the bridge, which still sends `get_trace_with_steps`. A step's
  `reasoning`, `actionTaken` and `result` are its `thought`, `action` and
  `observation`, and its conversation is its `sessionId`. _Code:_
  `reasoning/index.ts`, `transport/rest.ts`, `transport/rest-routes.ts`.
- **A trace and its steps carry every field NAMS returns.** `ReasoningTrace`
  gains `userId`, `errorKind`, `metrics`, `metadata`, `score` and
  `updatedAt`, and `ReasoningStep` gains `sessionId`, `metadata` and
  `createdAt`, on REST; the bridge transport leaves them absent. `metrics`
  and `metadata` keep their keys as written. _Code:_ `types.ts`,
  `reasoning/index.ts`, `transport/rest-routes.ts`.
- **`reasoning.addStep` works on REST.** It sends `POST /v1/reasoning/steps`
  with the trace id as `traceId` and the `thought`, `action` and
  `observation` as `reasoning`, `actionTaken` and `result`, and reads the step
  NAMS returns, numbered in its trace; it threw `NotSupportedError` before.
  NAMS requires a thought and an action, so on REST a step without either, or
  with either empty, is refused with `ValidationError` before any request.
  The bridge still sends `add_step` as it is. A step's `observation` is absent
  when the service sent `null`. _Code:_ `reasoning/index.ts`,
  `transport/rest.ts`, `transport/rest-routes.ts`.
- **REST: `reasoning.getSimilarTraces(task, options?)`** sends
  `POST /v1/reasoning/traces/similar` with the task as `query`, and `limit`
  and `successOnly`, and reads the traces NAMS finds, each with its steps and
  their tool calls. It threw `NotSupportedError` on REST. NAMS takes a `limit`
  of 1 to 20 and refuses another with `InvalidLimitError`. A tool call read
  from a search has no `result`: NAMS sends a tool call's output only with
  the trace itself. The bridge still sends `get_similar_traces`. _Code:_
  `types.ts`, `transport/rest-routes.ts`.
- **`reasoning.completeTrace` works on REST.** It sends
  `POST /v1/reasoning/traces/{traceId}/complete` with the `outcome` and
  `success` that it is given, and reads the completed trace NAMS returns; it
  threw `NotSupportedError` before. Without either it still marks the trace
  complete. The bridge still sends `complete_trace`. _Code:_
  `transport/rest-routes.ts`.
- **The ontology types carry the fields that the pinned spec declares**, so
  `update({ id, schema: version.document })` keeps them all:
  `EntityTypeDef.description` and `piiSensitive`, `PropertyDef.pii` and
  `default`, `RelationshipDef.description`, `cardinality` and `properties`,
  `OntologyDocument.extractionAliases`, `OntologyVersion.semverTag` and
  `createdBy`, and `OntologyRecord.sourceSha`, `createdBy` and `deletedAt`.
  A version has no parent version id: NAMS never sets the
  `parent_version_id` that the spec declares.
- **`create` and `update` send `message`**, the revision's commit-style note.
  `CreateOntologyOptions.name`, which was never sent, is optional and
  deprecated: NAMS takes the identity from `schema.domain`.
- **`migrate` sends `dedupByName`, and each `TypeMapping` its `matchBy` and
  `toPole`.**
- **`reasoning.startTrace` works on REST.** It sends
  `POST /v1/reasoning/traces` with the session id as `conversationId` and the
  task, and reads the trace NAMS returns; it threw `NotSupportedError` before.
  The bridge still sends `start_trace`. A trace's `outcome`, `success` and
  `completedAt` are absent until the trace is completed, where they were
  `null` when the service sent `null`. _Code:_ `reasoning/index.ts`,
  `transport/rest-routes.ts`.
- **`longTerm.addRelationship` returns `confidence` and `created`**, as
  NAMS sends them on REST: `created` is false when NAMS re-asserted a
  relationship that already existed. The bridge transport leaves both
  absent. _Code:_ `types.ts`, `long-term/index.ts`,
  `transport/rest-routes.ts`.
- **REST: `longTerm.mergeDuplicateEntities`** sends `POST
  /v1/entities/{id}/merge` and returns the entity that remains, which NAMS may
  have resolved from the target. With `canonicalName` it then names that
  entity with `PUT /v1/entities/{id}`. It is two requests, not one
  transaction: when the PUT fails, the merge has happened, and the call
  rejects with the PUT's error. It needs NAMS 2.4.1, which returns the entity
  from both requests. It failed with `NotSupportedError` on REST. _Code:_
  `transport/rest.ts`, `transport/rest-routes.ts`.
- **`MemoryClient.clearAllData()`** deletes all memory of the whole
  workspace, for every user: conversations and their messages, reasoning
  traces, steps and tool calls, entities with their aliases, relationships and
  feedback, and skills. The ontology, settings, members and API keys stay. On
  REST it sends `DELETE /v1/memory/all`, again while NAMS answers
  `incomplete`, until NAMS answers `deleted`. Each round can take up to about
  a minute, so its request times out after 60 seconds, or after the client's
  `timeout` when that is longer. On the bridge it sends
  `clear_all_data`, which the TCK conformance server calls before each
  scenario. _Code:_ `client.ts`, `transport/rest-routes.ts`.
- **`TransportError.code`** is the NAMS error code, such as `database_busy`.
  It is read from a body's `code` field, or from `error` when there is no
  `code`. _Code:_ `errors.ts`, `transport/rest.ts`.
- **`TransportError.retryAfter`** is the seconds from a `Retry-After` header
  given in seconds. An HTTP date is ignored. _Code:_ `errors.ts`,
  `transport/rest.ts`.
- **`AuthenticationError.responseBody`** is the parsed body of a REST 401 or
  403, such as `{ error: "not a member of workspace" }`. _Code:_ `errors.ts`,
  `transport/rest.ts`.
- **REST retries a request NAMS refused before acting.** A 409
  `database_busy`, a 429 `rate_limited`, or a 503 `writes_paused` or
  `user_partition_not_ready`, with `Retry-After` is sent again after that
  wait, POST included. A wait longer than `maxRetryWait` (default 120 s)
  fails at once with `retryAfter` set. A 429 with another code, a 5xx, or a
  refusal without `Retry-After` is not retried, whatever the method.
  _Code:_ `transport/rest.ts`.
- **REST retries a GET, PUT or DELETE that timed out or lost its
  connection**, after 0.5 s and then 1 s. A POST is not, because NAMS may
  have acted on it. _Code:_ `transport/rest.ts`.
- **`MemoryClient` options `maxRetries`, `maxRetryWait` and `signal`.**
  `maxRetries` (default 2) bounds the retries above, and `0` turns them off.
  `maxRetryWait` is in seconds. Aborting `signal` stops requests in flight and
  retry waits, and the call rejects with the signal's reason. They apply to
  the REST transport only. _Code:_ `types.ts`, `client.ts`,
  `transport/rest.ts`.

- **REST: where an observation or a reflection comes from.**
  `Observation.sourceMsgIds` names the messages an observation was made from,
  `Reflection.sourceObsIds` the observations a reflection was made from, and
  `Reflection.supersededById` the reflection that replaced it. The hosted
  service sends no window, so `Observation.windowStart` and `windowEnd` stay
  unset on REST. _Code:_ `types.ts`, `short-term/index.ts`,
  `transport/rest-routes.ts`.
- **REST: reads that NAMS cuts off say so.** `Conversation.truncated` (from
  `getConversation`) and `EntityGraph.truncated` are true when NAMS returned
  as many items as the limit, so there may be more. `getEntityGraph` takes a
  `limit` option (1 to 1000; NAMS's default is 250).
- **`query.cypher` pages its rows.** It takes an `offset`, and its result
  carries `offset`, `hasMore` and `nextOffset`: NAMS returns at most 1000 rows
  per call, and none past row 10,000.
- **`ConversationPage`, `EntityPage`, `EntitySort`, `SortOrder`,
  `GetEntityGraphOptions` and `CountEntitiesOptions`** are exported.
- **REST: `reasoning.getToolStats(toolName?)`** reads each tool's counters
  from `GET /v1/reasoning/tools/stats`, most-called first, with the tool name
  sent as `toolName`. It threw `NotSupportedError` on REST. The bridge still
  sends `get_tool_stats`.
- **`ToolStats.lastUsedAt`** is when the tool was last called. NAMS sends it;
  the bridge does not. A null `avgDurationMs` reads as absent. _Code:_ `reasoning/index.ts`,
  `transport/rest-routes.ts`.
- **`client.skills`**, a namespace for the skills that NAMS distills from a
  workspace's memory: `getCapabilities`, `generate`, `getRun`, `list`, `get`,
  `review`, `publish`, `delete`, `listPublished`, `download`, `verify`,
  `explainProvenance`, `getDrift` and `getGovernance`; `download` returns the
  zip's bytes as a `Uint8Array`. They are REST only: the bridge transport
  throws `NotSupportedError` before any request.
- **`skills.previewEdit`, `skills.commitEdit` and
  `skills.extractSubprocedure`**: check an edit of a skill's procedure without
  changing it (`SkillEditPreview`), queue a run that applies it as a new
  version for review, and queue a run that lifts steps into a sub-procedure
  skill. An edit is a list of `SkillEditOp`. REST only.
- **`client.workspace`**, a namespace for workspace administration:
  `create`, `list`, `get`, `rename`, `delete`, `provision`, `reprovision`,
  `listArchives`, `listMembers`, `inviteMember`, `removeMember`,
  `listInvitations`, `revokeInvitation`, `listMyInvitations`,
  `acceptInvitation`, `declineInvitation`, `leave`, `getDatabase`,
  `switchDatabase`, `testDatabaseConnection`, `revealDatabaseCredentials`,
  `getResolutionConfig`, `setResolutionConfig`, `getRelationsConfig` and
  `setRelationsConfig`, with their types (`Workspace`, `ProvisionResult`,
  `WorkspaceMember`, `WorkspaceInvitation`, `MemberInvite`, `DatabaseConfig`,
  `ResolutionConfig`, `RelationsConfig` and others). Most need a user token,
  which the client sends as it sends an API key, from `apiKey` or
  `tokenProvider`; NAMS refuses an API key with `ForbiddenError`. `create`,
  `list`, `listMyInvitations`, `acceptInvitation`, `declineInvitation` and
  `leave` act on the caller and send no `X-Workspace-Id`. On REST,
  `inviteMember` without exactly one of `email` and `userId`, and a switch to
  an external database without its connection, are refused with
  `ValidationError` before any request. They are REST only: the bridge
  transport throws `NotSupportedError` before any request. _Code:_
  `workspace/index.ts`, `transport/rest-routes.ts`, `transport/bridge.ts`.

### Changed

- **`workspaceId` is sent only where NAMS reads it.** The REST transport
  sends it as `X-Workspace-Id` on every request but those of `client.auth`
  (`/v1/auth`), which act on the account: with the header, NAMS narrowed an
  admin key to the caller's role in that workspace, and a browser's preflight
  to `/v1/auth` failed. The bridge transport no longer sends it. An
  `X-Workspace-Id` entry in `headers` still goes on every request, and
  `RestTransportOptions.workspaceId` sets the workspace of a `RestTransport`
  built by hand.
  _Code:_ `client.ts`, `transport/rest.ts`, `transport/rest-routes.ts`.
- **REST: `connect()` rejects with `BadRequestError` when NAMS answers 400**,
  as it does for an admin key without `workspaceId` (`workspace_id
  required`). It resolved before, and the next call failed. The error has
  `statusCode`, `responseBody` and `code`, and reads `connect failed: HTTP
  400: <code>`. _Code:_ `transport/rest.ts`.
- **REST: `longTerm.updateEntity` returns the entity of NAMS's answer** to
  `PUT /v1/entities/{id}`, and no longer reads it with a GET afterwards. It
  needs NAMS 2.4.1. _Code:_ `long-term/index.ts`, `transport/rest-routes.ts`.
- **REST: failures reject with a type for each status.** Existing
  `instanceof` and `statusCode` checks still match, since each type extends
  the class that status was thrown as before, but `error.name` changes:

  | Status | Type | Extends |
  | --- | --- | --- |
  | 400 | `BadRequestError` | `TransportError` |
  | 400 `invalid_limit` | `InvalidLimitError`, with the service's `max` | `BadRequestError` |
  | 403 | `ForbiddenError` | `AuthenticationError` |
  | 409 | `ConflictError` | `TransportError` |
  | 422 | `UnprocessableEntityError` | `TransportError` |
  | 424 | `ExternalDatabaseError` | `TransportError` |
  | 429 | `RateLimitError` | `TransportError` |
  | 503 | `ServiceUnavailableError` | `TransportError` |

  A 403 means the key is valid and may not do this, so asking for a new key
  does not help; `instanceof AuthenticationError` still matches it.
  `ValidationError` stays the SDK's own check before a request is sent, and a
  404 stays a `TransportError`. _Code:_ `errors.ts`, `transport/rest.ts`.
- **REST: a failure's message gives the status and the service's code and
  text.** It reads `<method> failed: HTTP <status>: <code>: <text>`, for
  example `list_conversations failed: HTTP 409: database_unavailable: workspace
  database is unavailable`, where it was `<method> failed: <code>` before. A
  text equal to the code is not repeated, and a body with neither reads
  `<method> failed: HTTP <status>`. A 401 or 403 from a call reads the same
  way instead of `Authentication failed: <status> <statusText>`; `connect()`
  and the bridge transport keep their messages. _Code:_ `transport/rest.ts`.

### Fixed

- **A workspace's `status`, `statusMessage`, `plan` and `role`, and a
  member's `email`, `name`, `role` and `joinedAt`, are absent when NAMS sends
  null**, where they were `null`.
- **`ontology.getActive` accepts the `review` validation mode**, which the
  pinned spec declares; it threw.
- **`ontology.importDocument` without `content` or `url` rejects with
  `ValidationError`**, before any request; it threw a plain `Error`.
- **REST: `recordToolCall` sends only the fields that NAMS declares.** It
  also sent `arguments` and `result`, which NAMS does not read, and sent
  `output` only when `result` was a string. It now sends `input` and
  `output` alone, with a `result` that is not a string as its JSON text. The
  bridge transport also sends that `output`. _Code:_ `reasoning/index.ts`,
  `transport/rest-routes.ts`.
- **REST: `auth.refreshAccessToken` works.** It sent the refresh token as
  `refreshToken`, which NAMS refuses with a 400, and read the access token
  from `access_token`, where NAMS sends `token`. A refresh token that NAMS
  refuses, such as one from an MCP OAuth grant, rejects with an
  `AuthenticationError`. _Code:_ `transport/rest-routes.ts`.
- **REST: `getEntityGraph` edges name their endpoints.** `source` and
  `target` were always unset, because the transport read names that NAMS does
  not send; it now reads `sourceId` and `targetId`. _Code:_
  `transport/rest-routes.ts`.
- **REST: `getEntityHistory` mentions have their time.** `timestamp` was
  always unset; the transport now reads the mention's `createdAt`. _Code:_
  `transport/rest-routes.ts`.
- **REST: `searchMessages` without a session searches every conversation.**
  It failed with a missing path parameter before any request; it now sends
  `POST /v1/messages/search` with the query and limit, and keeps the results
  at or above the threshold, as a search of one conversation does. _Code:_
  `transport/rest-routes.ts`, `transport/rest.ts`.

## 0.6.0 — 2026-10-22

Each entry below names the problem it fixes and the code that changed; the
tests are in `test/integration/rest-transport.test.ts` and
`test/integration/docs-contract.test.ts`.

### Fixed

- **REST: `getConversation` returns messages oldest first again.** The hosted
  service now lists a conversation's messages newest first, returning at most
  the newest 200 (50 by default). The REST transport clamps a `limit` above
  200 to 200, and reverses the page.
- **REST: `listSessions` pages past 200.** The service caps a page at 200
  conversations and answers a larger `limit` with 400 `invalid_limit`. The
  transport now follows `next_cursor` until `limit` are collected.
- **Strands memory store: the sink scan reads past 200 conversations.** It
  reads pages of 200, following the cursor, up to 1000 conversations.
- **REST: `listConversations({ userId })` filters by user.** The transport sent
  the filter as `user_id`, a query param the service ignores, so every listing
  covered the whole workspace. It now sends `userId`.
- **REST: `searchMessages` works against hosted NAMS.** Hosted NAMS
  rejects unknown body fields with 400, and 0.5.0 always sent `threshold`
  (default `0.7`), so every hosted message search failed with `unknown field:
  threshold`. The REST transport no longer sends it. A `threshold` you pass is
  now applied by the SDK to each result's `score` (text matches have none and
  are kept), and there is no default: 0.7 hid a real match scored 0.683.
  `Message` gains an optional `score`. The bridge still receives `threshold`.
  _Code:_ `short-term/index.ts` (`searchMessages`), `transport/rest.ts`
  (`bodyParams` on `search_messages`), `types.ts`.
- **REST: `addEntity` no longer sends `entityType` to hosted NAMS**, which
  accepts only `name`, `type`, `description` and `properties`. _Code:_
  `transport/rest.ts` (`bodyParams` on `add_entity`).
- **REST: entity relationships carry their type.** Hosted
  `GET /entities/{id}` names each relationship's type `relationshipType`, but
  0.5.0 read only `type`, so `Entity.relationships[].type` was `undefined` on
  every hosted entity. Worse, `addEntity` threw `ValidationError: Invalid
  merged entity response: relationship type` whenever the service merged the
  new name onto an entity that had any relationship. The SDK now reads
  `relationshipType`, then the deprecated `relType`, then `type` (bridge).
  `EntityRelationshipRef` gains optional `direction` (`"out"` is
  (entity)-[type]->(target), `"in"` is (target)-[type]->(entity)),
  `targetType`, `confidence` and `predicate`. A caller that writes every ref as
  (entity)-[type]->(target) should swap the ends when `direction` is `"in"`.
  _Code:_ `long-term/index.ts` (`toRelRef`, `mergedEntityDetail`), `types.ts`.
- **REST: keys inside `metadata` and `properties` are kept as written.** The
  transport converted every key between camelCase and snake_case, including the
  caller's own data, so `{ namsKind: "x" }` was read back as `{ nams_kind: "x" }`
  and `{ source_app: "web" }` was stored as `sourceApp`. An object under a
  `metadata` or `properties` key now crosses the wire unchanged in both
  directions (messages, bulk messages, conversations, entities, relationships).
  Data that 0.5.0 wrote with snake_case keys was stored camelCased and now reads
  back camelCased. The Mastra adapter's `mastraTitle` key is now read back, so a
  title survives the round trip on REST. _Code:_ `transport/casing.ts`.

### Added

- **`ActiveOntology.schemaHash`** — `ontology.getActive()` now returns the bound
  version's schema hash alongside its other binding metadata.
- **`AuthenticationError.statusCode`** — the HTTP status behind the error, 401
  (credentials rejected) or 403 (not allowed), so a caller can tell a wrong key
  from a missing permission without parsing the message. _Code:_ `errors.ts`,
  `transport/rest.ts`, `transport/bridge.ts`.
- **Per-user entities on REST.** `searchEntities(query, { userId })` returns
  only that user's entities, the ones hosted NAMS extracted from conversations
  created with that `userId` or stored for them; without it the search covers
  every user's entities and the shared ones, as before.
  `addEntity(name, type, { userId })` stores the entity in that user's memory
  (otherwise it is shared), and `getEntity(id, { userId })` finds it only in
  that user's memory and returns only relationships to that user's entities.
  `Entity.userId` names the user whose memory holds an entity, and is absent
  on a shared one. The REST transport now sends only the fields
  `POST /entities/search` and `POST /entities` accept. _Code:_
  `long-term/index.ts`, `transport/rest.ts`, `types.ts`.
- **`getEntityByName` on REST.** `getEntityByName(name, { type, userId })` calls
  `GET /entities/by-name` and returns the best match, or `null`. Matching
  follows the resolver: case, punctuation and corporate suffixes are ignored and
  aliases count, and because resolution is per type one name can match entities
  of several types, so pass `type` to pick one. 0.5.0 threw `NotSupportedError`
  on REST. _Code:_ `long-term/index.ts`, `transport/rest.ts`, `types.ts`
  (`GetEntityByNameOptions`).
- **`addRelationship` on REST.** `addRelationship(sourceId, targetId, type,
  { properties, userId })` calls `POST /relationships`. A type outside the
  workspace's allowlist is stored as `RELATED_TO`, and the returned
  `Relationship` then carries the name you sent as `predicate`. Both entities
  must belong to one user (`userId`'s, when given) or both be shared, otherwise
  the service answers 422 `cross_user_relationship`. 0.5.0 threw
  `NotSupportedError` on REST. _Code:_ `long-term/index.ts`,
  `transport/rest.ts`, `types.ts`.

### Changed

- **Strands memory store: `get_entity_graph` looks the entity up by name.** It
  called `searchEntities(name, { limit: 1 })`, which always returns the nearest
  entity, so an unknown name expanded an unrelated one and `entity not found`
  was never reported. It now calls `getEntityByName`, which returns no entity
  when nothing matches. _Code:_ `integrations/strands/store-tools.ts`.
- **BREAKING (behavioural): `ontology.getActive()` reads the binding from the
  active response.** It returns the `version` object the service sends with the
  active document, which can be older than the ontology's latest revision.
  0.5.0 instead composed `ontologyId`, `versionId`, `revision` and
  `validationMode` with extra `list()` and `get()` calls and took the latest
  revision, so it could report a version other than the one actually bound.
  - When the response carries no version metadata (a legacy document-only
    response, or `version: null`), `getActive()` now returns only `document`
    and leaves `ontologyId`, `versionId`, `revision`, `validationMode` and
    `schemaHash` undefined. 0.5.0 filled them in from the second lookup.
  - Malformed version metadata (a missing `id` or `ontology_id`, a
    non-positive `revision`, an unknown `validation_mode`, or a non-string
    `schema_hash`, `created_at`, `message` or `schema_json`, or a
    `schema_json` that is not an ontology document) throws a plain `Error`, as
    does a version whose `schema_json` conflicts with the active document.
    These are not `MemoryError` subclasses.

## 0.5.0 — 2026-09-22

### Added

- **`registerMemoryTools`** (`@neo4j-labs/agent-memory/mcp/register`) — registers
  the 12-tool memory surface on a high-level MCP `McpServer` in one call.
  `McpServer.registerTool` validates arguments and therefore requires Zod input
  schemas, which the JSON Schema from `createMemoryTools()` cannot satisfy; this
  new subpath carries the Zod half, plus annotations, an optional `only`
  allow-list and an `onCall` audit hook that reports tool name, argument **keys**
  (never values), duration and outcome. Dispatch failures are returned as
  `isError: true` tool results rather than thrown protocol errors. `zod` and
  `@modelcontextprotocol/sdk` are optional peer dependencies, required only by
  this subpath.
- **MCP tool annotations.** `createMemoryTools()` entries now carry
  `annotations` (`readOnlyHint` / `idempotentHint` / `destructiveHint: false`),
  matching the Python MCP server in this repository. The split is exported as
  `READ_ONLY_MEMORY_TOOLS` and `memoryToolAnnotations(name)` so a self-hosted
  server can apply the same policy to tools it adds.
- **`wrapStream` on the Vercel AI middleware** — `streamText` responses are now
  persisted. The stream is piped through a transform that accumulates every
  `text-delta` and writes one assistant message when `finish` arrives (or when
  the consumer cancels early), fire-and-forget so the stream never waits on a
  memory write. Previously the middleware declared only `transformParams` and
  `wrapGenerate`, so switching from `generateText` to `streamText` silently lost
  all assistant-side persistence.
- **`Neo4jMastraMemory.getThreadById(threadId)`** — reads a thread back through
  `getConversationMetadata`, including the title `createThread` folds into
  conversation metadata.
- **Optional peer dependencies** declared for the type-only framework SDKs:
  `@ai-sdk/provider`, `@modelcontextprotocol/sdk`, `@opentelemetry/api`,
  `@strands-agents/sdk` and `zod`. They were previously devDependencies only,
  even though the published `.d.ts` files reference them.
- **`Neo4jMemoryStore`** (`@neo4j-labs/agent-memory/integrations/strands`) — a
  Strands `MemoryStore` for long-term recall inside the agent loop. Hand it to
  `MemoryManager({ stores: [...] })`. Recall is entities-only, and its
  `get_entity_graph` tool traverses one hop, because the hosted service exposes
  no preference/fact search and no multi-hop traversal.

### Changed

- **BREAKING (type-level): the Vercel AI middleware now implements specification
  v4.** `agentMemoryMiddleware` returns `LanguageModelV4Middleware` from
  `@ai-sdk/provider` 4.x — the specification `ai` 7.x uses — and declares
  `specificationVersion: "v4"`, which it previously did not declare at all.
  `AgentMemoryLanguageModelMiddleware` is now an alias of that type, so the
  `as unknown as` cast adopters needed at the `wrapLanguageModel` boundary can be
  deleted. Projects still on `ai` 4/5/6 must pin `@neo4j-labs/agent-memory`
  0.4.x.
- **BREAKING (behavioural): the Vercel AI middleware now reads and writes the
  real prompt shape.** `transformParams` previously treated
  `params.prompt` as `Array<{ role, content: string }>`. The provider
  specification gives `system` content as a string and `user`/`assistant`
  content as an array of content parts, so the persisted "user message" was
  `[object Object]`-shaped for any non-trivial prompt, and injected history was
  emitted in a shape providers reject. Input is now flattened from its `text`
  parts (a multi-part message joins its text and ignores files), reflections and
  observations are injected as one `system` message, and recent messages are
  replayed as `user`/`assistant` turns with `{ type: "text" }` parts.
- `@strands-agents/sdk` devDependency raised to `^1.16.0` (verified against
  1.17.0); `@ai-sdk/provider` to `^4.0.10`; `@modelcontextprotocol/sdk` to
  `^1.30.0`; `@types/node` to `^22`; `typescript` to `^5.9`; `typedoc` to
  `^0.28`; `vitest` to `^5`. `@mastra/core` `^1.66` added as a devDependency so
  the Mastra gap is type-checked. `engines.node` raised to `>=22` — Node 20 is
  EOL, and `ai` 7 requires 22+.
- `npm run lint` now type-checks `test/` and `conformance/` as well as `src/`
  (via the new `tsconfig.test.json`). Test files were previously outside every
  type-check, which is how the middleware's integration test came to assert the
  wrong prompt shape.
- **`Neo4jMastraMemory` is documented as what it is**: a thin
  thread-and-message-history adapter in Mastra's vocabulary, not a Mastra
  `Memory` or storage adapter. Mastra 1.x takes a custom backend as a storage
  adapter (a `memory` domain extending `MemoryStorage` from
  `@mastra/core/storage`), and two of its nine abstract methods
  (`listMessagesById`, `updateMessages`) have no NAMS equivalent yet. The README
  and how-to page no longer show `new Agent({ memory })`, which never worked.
- The MCP module documentation no longer claims the hosted NAMS MCP server
  exposes "the same tool surface" — the hosted server is larger and scope-gated;
  this subpath is the 12-tool self-hosted subset.
- The deprecated `memory.<verb>` MCP tool aliases are now documented as slated
  for removal in 1.0. The previous note promised removal in 0.3, which passed.
- `Neo4jConversationManager` throws at `initAgent` when paired with a
  `Neo4jMemoryStore` that has `extraction` enabled — both sides would ingest the
  same turns.

### Fixed

- **The Vercel AI middleware no longer re-persists the same user turn on every
  step of a tool loop.** `transformParams` runs once per model call, and in a
  multi-step `generateText` the same user message is still the most recent `user`
  entry in the prompt, so each step wrote it again. The middleware now remembers
  the last user text it wrote (and forgets it if the write failed, so the next
  call retries).
- **`Neo4jMastraMemory.createThread` no longer collapses every thread of a
  resource into one** on transports with no `createConversation`: the
  synthesized id is now `{resourceId}:{uuid}` rather than the bare
  `resourceId`. It also no longer writes an explicit `mastraTitle: undefined`
  key into conversation metadata when no title is given.
- **`connectMemoryToAgent` now asserts the public `ConversationManager` surface**
  before casting to it. Strands' abstract class declares a `protected` member,
  which makes structural assignment impossible from a class we cannot `extend`
  (it arrives through a dynamic import) — but a rename of `name` / `reduce` /
  `initAgent` now fails compilation instead of being swallowed by the cast.
- **`longTerm.expandGraph(...)` over REST.** Its payload was nested under a
  literal `body` key, so the hosted service rejected every call with
  `nodeId is required`. The method has been unusable against `/v1` since it
  landed.
- **`longTerm.addEntity` no longer returns a malformed Entity when the
  hosted service auto-merges the create onto an existing entity.** NAMS
  resolves-before-create: a sufficiently similar name responds
  `{id, resolution: "merged", merged_into, confidence}` with no
  `name`/`type`, which previously flowed into an Entity with `undefined`
  name and type. The client now follows up with `GET /entities/{id}` and
  returns the canonical merged-into entity. Fallback is limited to HTTP 404
  or empty/incomplete canonical responses with a valid merge ID; other errors
  propagate. Fallback entities use a lowercase hosted type and a client-generated
  ISO creation timestamp. The additive optional `Entity.metadata` preserves
  canonical metadata and exposes merge details in `nams_resolution`, including
  a `fallback` flag and separate `merge_confidence`; merge scores no longer
  populate entity confidence. Missing IDs and malformed canonical fields are
  rejected before conversion. Optional null fields are normalized to `undefined`
  on entities, inline relationship references, preferences, facts, and mentions.

## 0.4.0 — NAMS alignment

Adds workspace addressing, a first-class ontology surface
(`client.ontology`), a `conversationId` alias on the short-term methods,
and an explicit `longTerm.waitForExtraction(...)` await for the
asynchronous NAMS extraction pipeline. First release cut from the
polyglot `neo4j-labs/agent-memory` repository, published under
namespaced `typescript-v*` tags.

### Added

- **Workspace addressing.** `MemoryClientOptions.workspaceId` (and the
  `MEMORY_WORKSPACE_ID` environment variable) is transmitted automatically as
  the `X-Workspace-Id` header on every request — required by header-scoped
  deployments (e.g. the development/staging service). An explicit
  `X-Workspace-Id` entry in `headers` wins; unset is harmless on production.
- **Ontology surface (`client.ontology`).** `list()`, `get()`, `getActive()`,
  `clone()`, `create()`, `update()`, `activate()`, `delete()` over the NAMS
  domain-ontology engine, with typed models (`OntologySummary`,
  `OntologyVersion`, `OntologyDocument`, …) and `permissive`/`strict`
  validation modes. `getActive()` surfaces the active version's
  `validationMode`.
- **`conversationId` alias** on short-term methods (`addMessage`,
  `getConversation`, `searchMessages`, `clearSession`) as an alias for
  `sessionId` (`sessionId` wins).
- **`longTerm.waitForExtraction(...)`** — await the asynchronous NAMS
  extraction pipeline explicitly (polls entity search for `expectedNames` /
  a `predicate`; returns a boolean).

### Changed

- Repository moved from
  [`neo4j-labs/agent-memory-tck`](https://github.com/neo4j-labs/agent-memory-tck)
  (source SHA `4603b91f`) to
  [`neo4j-labs/agent-memory`](https://github.com/neo4j-labs/agent-memory),
  alongside the Python SDK. No code changes — `package.json` repository
  and homepage fields point at the new location.
- Documentation is now served from
  [neo4j.com/labs/agent-memory/](https://neo4j.com/labs/agent-memory/)
  under the unified Antora site. TypeDoc API reference is bundled with that
  site — see the
  [TypeScript API reference](https://neo4j.com/labs/agent-memory/reference/typescript-api).
- Release tags are now namespaced as `typescript-v*` (e.g.
  `typescript-v0.3.0`); the Python SDK uses `python-v*`.

### Fixed

- `npm run lint` now invokes only `tsc --noEmit`. The previous script
  chained `eslint src/` but `eslint` was never in `devDependencies` and
  no `.eslintrc*` / `eslint.config.*` ever existed — the second half
  silently failed on TCK CI and now blocks the new TypeScript CI. Adding
  eslint properly (config + rule choices + likely codebase touch-ups) is
  deferred to a follow-up PR.

## 0.3.0 — Beta launch

Beta launch release for the hosted-service-first TypeScript client.

### Added

- `MemoryClient` with `shortTerm`, `longTerm`, `reasoning`, `query`, and
  `auth` subclients
- Featured framework integrations:
  - `@neo4j-labs/agent-memory/middleware/vercel-ai` — Vercel AI SDK
    middleware with three-tier context injection and automatic
    persistence
  - `@neo4j-labs/agent-memory/mcp` — the 12 standard MCP tool
    definitions plus a dispatcher
  - `@neo4j-labs/agent-memory/integrations/langchain` —
    `Neo4jChatMessageHistory` and `Neo4jEntityRetriever` (duck-typed)
  - `@neo4j-labs/agent-memory/integrations/mastra` — `Neo4jMastraMemory`
    provider (duck-typed)
  - `@neo4j-labs/agent-memory/integrations/strands` — AWS Strands Agents
    integration: `Neo4jSessionStorage` (SnapshotStorage backend),
    `Neo4jConversationManager` (three-tier context injection layered on
    top of an inner manager), `registerReasoningHooks` + `connectMemoryToAgent`
    factory. Compatible with `@strands-agents/sdk@^1.2.0`.
- `@neo4j-labs/agent-memory/testing` — `BridgeTransport` for TCK
  conformance testing
- Zero-config construction: defaults endpoint to
  `https://memory.neo4jlabs.com/v1`; reads `MEMORY_API_KEY` from
  environment
- Lazy `connect()`: the first request acts as the implicit auth check;
  explicit `connect()` is supported for fail-fast startups
- Auto User-Agent header with caller override
- `requestId` propagated onto every `MemoryError` from the
  `x-request-id` (or equivalent) response header
- `logger` constructor option emitting typed `request` / `response` /
  `error` events
- Edge runtime support: Cloudflare Workers, Vercel Edge (with explicit
  `apiKey` pattern)
- TCK Bronze conformance via the polyglot test suite

### Breaking

- `BridgeTransport` is no longer exported from the package root. Import it
  from `@neo4j-labs/agent-memory/testing` instead.
- Deprecated `HttpTransport` / `HttpTransportOptions` aliases were removed.
