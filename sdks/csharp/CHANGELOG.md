# Changelog

All notable changes to the `Neo4j.Nams` NuGet package are documented in this
file. The format is based on
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/) and this project
follows [Semantic Versioning](https://semver.org).

## [Unreleased]

### Breaking

- **`LongTerm.AddRelationshipAsync` takes a `confidence`**, after
  `properties` and before `userId`, so a call that passed `userId` by
  position names it now: `AddRelationshipAsync(sourceId, targetId, type,
  userId: "alice")`. NAMS stores the confidence and returns it, above 0 and
  at most 1, and takes 1 when it is null. One of 0 or below or above 1, which
  NAMS refuses with its 400, and NaN or an infinity, which JSON cannot carry,
  throw `ValidationException` before any request. The bridge transport throws
  `NotSupportedException` for a confidence before any request: the TCK
  bridge protocol's `add_relationship` has no field for it.

- **`LongTerm.AddEntityAsync` takes `properties` after `description`**, so a
  call that passed `userId` by position names it now:
  `AddEntityAsync(name, type, description, userId: "alice")`.

- **`LongTerm.GetRelatedEntitiesAsync` returns a `RelatedEntityList`**, not a
  `List<Entity>`: `Entities` and `Truncated`, each entity a `RelatedEntity`,
  an `Entity` with its `Hops`. It takes `limit` and `userId` before the
  `CancellationToken`, so a call that passed the token by position names it
  now. On the bridge transport `Truncated` and `Hops` are null, and a `limit`
  throws `NotSupportedException` before any request.

- **The Skills methods return typed results**, with the properties that the
  pinned spec now declares for each response: `SkillCapabilities`,
  `GenerateSkillResult`, `SkillRun`, `SkillDetail`, `ReviewSkillResult`,
  `PublishSkillResult`, `DeleteSkillResult`, `PublishedSkills`,
  `SkillVerification`, `SkillProvenance`, `SkillDriftReport` and
  `SkillGovernance`, in `Neo4j.Nams.Models`, where they returned a
  `JsonElement`. A field that NAMS sends as null is null. `ListAsync` returns
  `List<SkillSummary>`, and `PublishedSkills.Schema` is the manifest's
  `$schema`.
- **`OntologyVersion.SemverTag`, `DatabaseConnection.ExpiresAt` and
  `DatabaseConnections.Ro` are removed.** NAMS never sent them, and its spec
  no longer declares them.
- **`WorkspaceMember.Role` is a `string?`.** NAMS sends no role for a
  membership stored without one.
- **A `CancellationToken` passed by position to `ReprovisionAsync`** no longer
  compiles: the method takes `restoreFromArchive` first, as `ProvisionAsync`
  does. Pass it as `ct:`.

- **A `CancellationToken` passed by position to `StartTraceAsync`,
  `RecordStepAsync`, `RecordToolCallAsync`, `CompleteTraceAsync` or
  `GetSimilarTracesAsync` no longer compiles**: their new optional parameters
  (see Added) come before it. Pass it as `ct:`.
- **A `userId` parameter comes before `ct`** in
  `ShortTerm.ListConversationsAsync` and `SearchMessagesAsync`,
  `LongTerm.AddEntityAsync`, `SearchEntitiesAsync`, `ListEntitiesAsync`,
  `GetEntityAsync`, `GetEntityHistoryAsync`, `GetEntityGraphAsync` and
  `AddRelationshipAsync`, and `Reasoning.GetSimilarTracesAsync` and
  `ListTracesAsync`, and `type` and `userId` before it in
  `LongTerm.GetEntityByNameAsync`. A call that passes the token by position
  names it now: `ct: token`.
- **A user on the bridge transport throws `NotSupportedException`**, before
  any request, on every method but `ShortTerm.CreateConversationAsync`: the
  TCK bridge protocol gives no other method a user.
- **The paging and filter options that only NAMS takes throw
  `NotSupportedException` on the bridge transport**, before any request,
  where the bridge sent them: `cursor` in `ShortTerm.ListConversationsAsync`,
  `type` in `LongTerm.SearchEntitiesAsync` and `GetEntityByNameAsync`,
  `limit` in `LongTerm.GetEntityGraphAsync`, `offset` in
  `Reasoning.ListTracesAsync` and `offset` in `Query.CypherAsync`. The TCK
  bridge protocol has no field for them. The Semantic Kernel
  `MemoryConnector.SearchAsync` with a `type` throws the same way on the
  bridge. The REST transport sends them as before.
- **`ShortTerm.DeleteConversationAsync` returns a `DeleteConversationResult`**,
  and takes an optional `ConversationPurge? purge` before the
  `CancellationToken`: a call that passed the token by position names it
  (`ct: token`). `ConversationPurge.Extracted` also removes what was extracted
  only from the conversation: its entities and their aliases, and the
  relationships between them. It sends `purge=extracted`, and `Purged` holds
  the `PurgeCounts` (`Entities`, `Relationships`, `Aliases`) that NAMS
  removed; without a purge `Purged` is null and the entities stay. Only the
  delete that removes the conversation can purge. On the bridge transport,
  whose `delete_conversation` takes no purge, a purge throws
  `NotSupportedException` before any request.
- **`ShortTerm.ListConversationsAsync` returns one page**, a
  `ConversationPage` with `Conversations` and `NextCursor`. Pass `NextCursor`
  as the new `cursor` parameter to read the next page; it is null on the last
  one. `cursor` comes before `ct`, so a call that passes the token by position
  names it now: `ct: token`.
- **`LongTerm.ListEntitiesAsync` returns one page**, an `EntityPage` with
  `Entities` and `NextCursor`. NAMS returns at most `limit` entities (50 by
  default, 200 at most); pass `NextCursor` as `cursor` to read the next page.
  NAMS sets it whenever the page is full, so the page after a full last one
  is empty; it is null when there are no more, and on the bridge transport.
  The new parameters come before `ct`, so a call that passes the token by
  position names it now: `ct: token`.
- **`Reasoning.ListTracesAsync` returns one page**, a `TracePage` with
  `Traces` and `HasMore`, and takes a new `offset` parameter before `ct`, so a
  call that passes the token by position names it now: `ct: token`. `limit`
  is an `int?` that sends no limit when null, where it sent 100: on REST the
  page holds NAMS's default of 20, and NAMS refuses a `limit` outside 1 to 100
  with a 400. NAMS pages by offset, with no cursor: read the next page from
  `offset` plus the traces read while `HasMore` is true. On the bridge
  `HasMore` is null.
- **`LongTerm.GetEntityGraphAsync` and `Query.CypherAsync` take a new
  parameter before `ct`** (`limit` and `offset`), so a call that passes the
  token by position names it now: `ct: token`.
- **The `Neo4j.Nams.Mcp` namespace is removed.** `McpHandler` and
  `McpToolDefinition` gave an application's own LLM a copy of 12 memory tools,
  with inputs that differ from the hosted tools. Connect agents to the hosted
  NAMS MCP server at `https://memory.neo4jlabs.com/mcp` instead.
- **REST: user data keeps its keys in both directions.** The REST transport
  maps the fields of each operation by the names in the pinned spec, and no
  longer converts every key between snake_case and camelCase. Conversation and
  message metadata and Cypher parameters are sent as written, so a metadata
  key `source_app` is stored as `source_app` and a query that uses `$user_id`
  gets its parameter. Metadata and Cypher `Rows` come back as stored, so a key
  `traceId` reads back as `traceId`, not `trace_id`. Metadata that an earlier
  version stored with a multi-word key was stored in camelCase (`sourceApp`),
  and now reads back that way. Cypher `Stats` come back as NAMS sends them.
- **`AccessTokenPair.ExpiresIn` is an `int?`.** NAMS sends no lifetime with a
  refreshed token, so `RefreshAccessTokenAsync` leaves it `null` on REST,
  where it was `0`.
- **Conversation and message metadata is `Dictionary<string, string>`**, as
  NAMS stores it; NAMS answered 400 to any other value. The `metadata` of
  `AddMessageAsync` and `CreateConversationAsync`, and `Metadata` of
  `BulkMessageInput`, `Message` and `Conversation`, take it. A value that is
  not a string read back, which only the TCK reference bridge sends, is its
  JSON text (`0.87` as `"0.87"`).
- **API keys follow the NAMS key model.** `Auth.CreateApiKeyAsync(label,
  category, workspaceId, allowProvision)` takes a required `ApiKeyCategory`,
  `Workspace` or `Admin`, and no `scopes`: NAMS sets a key's scopes from its
  category. A workspace key needs `workspaceId`; NAMS refuses `workspaceId`
  and `allowProvision` for an admin key. `ListApiKeysAsync()` and
  `RevealApiKeyAsync(keyId)` no longer take a workspace ID, which NAMS has no
  parameter for: the list holds the caller's keys of every workspace. On
  REST, `Scopes` is read from the comma-separated string that NAMS sends.
  `ApiKey` gains `Category` and `RevokedAt`, and its `WorkspaceId` and
  `CreatedAt` are nullable. The key methods throw `NotSupportedException` on
  the bridge transport, before any request: the TCK bridge protocol has no
  API-key methods.
- **`Auth.RefreshAccessTokenAsync` throws `NotSupportedException` on the
  bridge transport, before any request.** The TCK bridge protocol has no
  refresh method, and a bridge answered the `refresh_access_token` that it
  sent with a 404. REST is unchanged.

### Added

- **REST: `LongTerm.CountEntitiesAsync(userId)`** returns the number of
  entities in the workspace, or in one user's memory, as a `long`, from
  `GET /v1/entities/count`; an entity merged into another is not counted.
  The bridge transport throws `NotSupportedException` before any request.
- **REST: `LongTerm.ListEntitiesAsync` takes `sort`, `order`, `cursor`,
  `from` and `to`.** `sort` is an `EntitySort` (`Name`, `Type`, `Confidence`,
  or NAMS's default `UpdatedAt`), and NAMS lists only the entities that have
  a value for it; `order` is a `SortOrder` (`Asc`, or NAMS's default
  `Desc`). `from` and `to` are `DateTimeOffset`s, sent as RFC 3339 in UTC,
  and keep the entities created at or after, and at or before, them. The
  bridge transport throws `NotSupportedException` for each before any
  request.
- **REST: `LongTerm.GetEntityGraphAsync` takes `type`, `from` and `to`**,
  before `ct`; `type: "__other__"` keeps the entities whose type the active
  ontology does not declare. `EntityGraph.Truncated` is the `truncated` that
  NAMS sends, where the SDK computed it from the limit. The bridge transport
  throws `NotSupportedException` for each before any request.
- **REST: `MemoryClient.Reviews`, the entity-resolution review queue.**
  `Reviews.ListAsync(status, band, limit, offset)` returns one `ReviewPage`
  of `GET /v1/reviews`: its `ReviewPair`s, and `Truncated` when NAMS
  returned as many as the limit (50 when none is given).
  `Reviews.GetStatsAsync()` returns the queue's `ReviewStats`.
  `Reviews.DecideAsync(sourceId, targetId, action, mergeInto, resolvedType,
  skipReason)` confirms, rejects, redirects (`ReviewAction.MergeInto`) or
  skips one pair and returns a `ReviewDecision`;
  `Reviews.ReopenAsync(sourceId, targetId)` puts it back in the queue,
  reversing a merge, and returns a `ReopenedReview`. Both compute the pair's
  pairId as NAMS does. The bridge transport throws `NotSupportedException`
  for each before any request.
- **REST: `Ontology.ListPendingTypesAsync(ontologyId = null)`** lists the
  types that extraction met and the ontology did not declare, the most often
  seen first, as `PendingType` values (`Id`, `Label`, `Status`, `Count`,
  `VersionId`, `FirstSeenEntityId`, `FirstSeenAt`). Without an ontology it
  reads `GET /v1/ontologies/pending-types`, the types met under the
  workspace's active version; with one, `GET /v1/ontologies/{id}/pending-types`,
  those met under any version of that ontology, and a blank one throws
  `ValidationException` before any request. `Status` is the string that NAMS
  sends: pending, review, rejected or mapped, and a status that NAMS adds
  reads as it is.
- **REST: `Ontology.MapPendingTypeAsync(ontologyId, pendingTypeId, target)`**
  maps a pending type to an entity type that the ontology declares, with
  `POST /v1/ontologies/{id}/pending-types/{ptId}/map`: NAMS stores a new
  revision, with the type's label as an extraction alias of `target`, and
  returns it as an `OntologyVersion`. The revision is not active until
  `Ontology.ActivateAsync` binds it. Both methods are REST only: the bridge
  transport throws `NotSupportedException` before any request.
- **REST: `LongTerm.BulkAddEntitiesAsync(entities)`** creates up to 100
  entities with `POST /v1/entities/bulk`, in order, each resolved against
  those before it. Each `NewEntity` has `Name`, `Type`, `Description`,
  `Properties` and its own `UserId`. The `BulkEntitiesResult` counts the
  entities created, merged, queued for review and failed, and has one
  `BulkEntityOutcome` per entity sent, by `Index`: its `Id` and `Resolution`
  (with `MergedInto` or `DuplicateOf`), or the `Error` that NAMS reports for
  an entity it did not write. NAMS writes the others and answers 200, so a
  failed entity throws nothing. A longer or empty list throws NAMS's 400,
  `BadRequestException`.
- **REST: `LongTerm.BulkAddRelationshipsAsync(relationships)`** creates up to
  100 relationships with `POST /v1/relationships/bulk`. Each
  `NewRelationship` has `SourceId`, `TargetId`, `RelationshipType`,
  `Confidence`, `Properties` and its own `UserId`. The
  `BulkRelationshipsResult` counts the relationships created, reasserted and
  failed, and has one `BulkRelationshipOutcome` per relationship sent, with
  its `Id` or its `Error`. A `Confidence` that `AddRelationshipAsync` refuses
  throws `ValidationException` for the whole call, before any request.
- **REST: `LongTerm.ExpandGraphAsync(nodeId, loadedIds, depth, userId)`**
  reads the neighbourhood of a node of any memory label with
  `POST /v1/graph/expand`: the new neighbours, as `ExpandedNode` (`Id`,
  `Labels`, and its `Properties` as NAMS stores them, as `JsonElement`
  values), the relationships among them, the node and `loadedIds`, as
  `ExpandedEdge`, and `Truncated`, `Total` and `Shown`, since NAMS returns 200
  new neighbours at most. `depth` is 1 to 3, NAMS's default 1; another
  throws `ValidationException` before any request.
- **`LongTerm.AddEntityAsync` takes `properties`**, the entity's typed
  property values, sent with their keys as written. On the bridge transport
  they throw `NotSupportedException`, before any request.
- The bulk methods and `ExpandGraphAsync` are REST only: the bridge transport
  throws `NotSupportedException` before any request. A blank `UserId`, on any
  item of a bulk call, throws `ValidationException`.
- **REST: `LongTerm.GetRelatedEntitiesAsync(entityId, ...)`** walks the
  relationships between entities from one entity, in both directions, with
  `GET /v1/entities/{id}/related`. It takes `relationshipType`, `depth` (1 to
  3; another throws `ValidationException` before any request), `limit` and
  `userId`, and returns the entities nearest first, each with its `Hops`,
  and `Truncated` when NAMS reached more. An unknown entity, or one outside
  the user's memory, throws NAMS's 404 as a `NotFoundException`.
- **REST: `Ontology.GetVersionAsync(ontologyId, revision)`** reads one
  revision of an ontology, with its document, from
  `GET /v1/ontologies/{id}/versions/{revision}`. REST only.
- **`DatabaseSwitch.Retry` and `Message`.** A switch to a managed database
  that is still starting answers 202 with `Retry` and `Status`
  `provisioning`: the workspace is already managed, and
  `Workspace.ProvisionAsync` continues the work.
- **`ResolutionConfig.CorefMerge` and `VectorOverfetch`**, read from NAMS and
  sent by `Workspace.SetResolutionConfigAsync`.
- **`Workspace.ReprovisionAsync(restoreFromArchive)`** restores a snapshot,
  as `ProvisionAsync` does.
- **`Reasoning.SearchStepsAsync(query, limit, successOnly, minScore, userId)`**
  sends `POST /v1/reasoning/steps/search` and returns the steps like the query
  as `StepMatch` values: each step as a trace returns it, with its `Score` and
  its trace's `Task`, `Outcome` and `Success` beside it. NAMS ranks the steps
  by similarity when its embedding service answers, and otherwise matches the
  text of their thought, action and observation. `limit` is 1 to 50 (NAMS's
  default is 10), and `userId` keeps only the steps of that user's
  conversations; an argument left null is not sent, and a blank `userId`
  throws `ValidationException`. REST only: the bridge transport throws
  `NotSupportedException` before any request.
- **`Reasoning.LinkTraceToMessageAsync(traceId, messageId)`** sends
  `PUT /v1/reasoning/traces/{traceId}/message`: it records the message that
  started a trace that was started before the message was known. REST only.
- **Traces, steps and tool calls take the fields that only NAMS takes.**
  `StartTraceAsync` takes `metadata` and `triggeredByMessageId`;
  `RecordStepAsync` takes `traceId`, which records the step as the trace's
  next step, and `metadata`; `RecordToolCallAsync` takes `messageId` and
  `touchedEntityIds`; `CompleteTraceAsync` takes `errorKind`, `metrics` and
  `relatedEntityIds`; `GetSimilarTracesAsync` takes `minScore` and
  `sessionId`. A metric that is NaN or infinite throws `ValidationException`
  before any request. The TCK bridge protocol has no field for any of them,
  so the bridge transport throws `NotSupportedException`, before any request,
  when one is given.
- **`AgentStep` gains `TraceId` and `StepNumber`** on REST, from
  `RecordStepAsync`, `ListStepsAsync` and `GetTraceByConversationAsync`, for a
  step recorded under a trace.
- **`Reasoning.ListTracesAsync` works on REST.** It sends
  `GET /v1/reasoning/traces` with the session id as `conversationId`, and
  reads each trace with its steps and their tool calls, as
  `GetTraceWithStepsAsync` does; it threw `NotSupportedException` before.
  NAMS sends no tool output in the list, so a listed tool call's `Output` is
  null. The bridge still sends `list_traces`.
- **`userId` on every method whose NAMS operation takes it**:
  `ShortTerm.ListConversationsAsync` and `SearchMessagesAsync`,
  `LongTerm.AddEntityAsync`, `SearchEntitiesAsync`, `GetEntityByNameAsync`,
  `ListEntitiesAsync`, `GetEntityAsync`, `GetEntityHistoryAsync`,
  `GetEntityGraphAsync` and `AddRelationshipAsync`, and
  `Reasoning.GetSimilarTracesAsync` and `ListTracesAsync`. A read with a user
  returns only that user's memory, so shared entities are left out; a read
  without one returns every user's memory and the shared one. `Entity.UserId`
  is the user whose memory holds the entity, and null on a shared one.
  `SearchMessagesAsync` with a session and a user sends
  `POST /v1/messages/search` with both, since the session's route takes no
  user. An `AddEntityAsync` with a user that NAMS merges reads the merged
  entity in that user's memory. A blank `userId`, empty or whitespace only,
  throws `ValidationException` before any request, on both transports. REST
  only.
- **`LongTerm.GetEntityByNameAsync` takes `type`**, which keeps the matches of
  that type.
- **`MemoryClient.DeleteUserMemoryAsync(userId)`** deletes one user's memory:
  the conversations created with that user, with everything they own, and the
  entities in that user's memory. It sends `DELETE /v1/memory` again while
  NAMS answers `incomplete`, and returns a `UserMemoryDeletion`, whose
  `Deleted` adds up what every call deleted. Each call can take up to about a
  minute, so its request times out after 60 seconds, or after
  `MemoryClientOptions.Timeout` when that is longer. REST only: it throws
  `NotSupportedException` on the bridge.
- **`ShortTerm.GetExtractionStatusAsync(conversationId)`** reads where entity
  extraction stands for each of the conversation's messages, oldest first: an
  `ExtractionStatus` with `Messages`, each a `MessageExtractionStatus` (`Id`,
  `Role`, `Status`, `LastRunAt`, `Attempts`, `Error`), and `Summary`, the
  number of messages in each state keyed as NAMS names it. `Status` is an
  `ExtractionState`: `Pending`, `Processing`, `Done`, `Error` or `Skipped`, and
  `Unknown` for a state this SDK does not know. It sends
  `GET /v1/conversations/{id}/extraction-status`. The bridge transport throws
  `NotSupportedException` before any request, since the bridge protocol has no
  such method.
- **`Reasoning.GetTraceWithStepsAsync` works on REST.** It sends
  `GET /v1/reasoning/traces/{traceId}` and reads the trace with its steps in
  step order, each with its tool calls in time order; it threw
  `NotSupportedException` before. A trace NAMS does not find (404) is null,
  not a `NotFoundException`, as on the bridge, which still sends
  `get_trace_with_steps`. A step's `reasoning`, `actionTaken` and
  `result` are its `Thought`, `Action` and `Observation`, and its
  conversation is its `SessionId`.
- **A trace, its steps and their tool calls carry every field NAMS returns.**
  `ReasoningTrace` gains `UserId`, `ErrorKind`, `Metrics`, `Metadata`,
  `Score` and `UpdatedAt`; `ReasoningStep` gains `SessionId`, `Metadata` and
  `CreatedAt`; `ToolCall` gains `Input` and `Output`, the text NAMS stores as
  it is, and `CreatedAt`, which `ExplainStepAsync` and
  `GetTraceByConversationAsync` now read too. They are null on the bridge
  transport, and a tool call's `Arguments` and `Result` on REST. `Metrics`
  and `Metadata` keep their keys as written.
- **`Reasoning.AddStepAsync` works on REST.** It sends
  `POST /v1/reasoning/steps` with the trace ID as `traceId` and the thought,
  action and observation as `reasoning`, `actionTaken` and `result`, and reads
  the step NAMS returns, numbered in its trace; it threw
  `NotSupportedException` before. NAMS requires a thought and an action, so on
  REST a step without either, or with either empty, throws
  `ValidationException` before any request. The bridge still sends `add_step`
  as it is.
- **REST: `Reasoning.GetSimilarTracesAsync`** sends
  `POST /v1/reasoning/traces/similar` with the task as `query`, and `limit`
  and `successOnly`, and reads the traces NAMS finds, each with its steps and
  their tool calls. It threw `NotSupportedException` on REST. NAMS takes a
  `limit` of 1 to 20 and refuses another with `InvalidLimitException`. The
  bridge still sends `get_similar_traces`.
- **`Reasoning.CompleteTraceAsync` works on REST.** It sends
  `POST /v1/reasoning/traces/{traceId}/complete` with the `outcome` and
  `success` that it is given, and reads the completed trace NAMS returns; it
  threw `NotSupportedException` before. Without either it still marks the
  trace complete. The bridge still sends `complete_trace`.
- **`MemoryClientOptions.WorkspaceId` names the workspace that an
  account-wide (admin) API key acts on**, read from `MEMORY_WORKSPACE_ID` when
  it is null. The REST transport sends it as `X-Workspace-Id` on every request
  but those of `client.Auth`, which act on the account; the bridge transport
  sends none. A workspace key needs none, and NAMS refuses another workspace
  with 403. An `X-Workspace-Id` in `Headers` wins. `RestTransport` takes it as
  its `workspaceId` parameter.
- **REST: `ConnectAsync` throws `BadRequestException` when NAMS answers 400**,
  as it does for an admin key without a workspace (`workspace_id required`).
  It returned before, and the next call failed.
- **REST: `MemoryClient.Ontology`**, the ontologies that extraction
  validates against: `ListAsync`, `GetAsync`, `GetActiveAsync`,
  `CloneTemplateAsync`, `CreateAsync`, `UpdateAsync`, `ActivateAsync`,
  `DeleteAsync`, `ImportDocumentAsync`, `DiffAsync`, `MigrateAsync` and
  `GetMigrationAsync`, on `Neo4j.Nams.Ontologies.OntologyClient`,
  with the models `OntologySummary`, `Ontology`, `OntologyRecord`,
  `OntologyVersion`, `OntologyDocument`, `DomainInfo`, `EntityTypeDef`,
  `PropertyDef`, `RelationshipDef`, `ActiveOntology`, `OntologyImportResult`,
  `ImportWarning`, `OntologyDiff`, `EntityTypeDiff`, `EntityTypeChange`,
  `TypeRename`, `RelationshipDiff`, `ModeChange`, `TypeMapping`,
  `MigrationSpec` and `MigrationJob`. On the bridge transport each method
  throws `NotSupportedException` before any request: the TCK bridge protocol
  has no ontology methods.
- **`Reasoning.StartTraceAsync` works on REST.** It sends
  `POST /v1/reasoning/traces` with the session ID as `conversationId` and the
  task, and reads the trace NAMS returns; it threw `NotSupportedException`
  before. The bridge still sends `start_trace`.
- **REST: `LongTerm.AddRelationshipAsync` sends `POST /v1/relationships`.**
  It threw `NotSupportedException` on REST. `Relationship` has `Predicate`,
  `Confidence` and `Created`, as NAMS returns them: `Predicate` is the type as
  written when NAMS stored the relationship under its fallback type, and
  `Created` is false when NAMS re-asserted one that already existed. The
  bridge transport leaves the three null.
- **REST: `LongTerm.MergeDuplicateEntitiesAsync`** sends `POST
  /v1/entities/{id}/merge` and returns the entity that remains, which NAMS may
  have resolved from the target. With `canonicalName` it then names that
  entity with `PUT /v1/entities/{id}`. It is two requests, not one
  transaction: when the PUT fails, the merge has happened, and the call throws
  the PUT's error. It needs NAMS 2.4.1, which returns the entity from both
  requests. It threw `NotSupportedException` on REST.
- **REST: reads that NAMS cuts off say so.** `Conversation.Truncated` (from
  `GetConversationAsync`) and `EntityGraph.Truncated` are true when NAMS
  returned as many items as the limit, so there may be more; they are null on
  the bridge transport. NAMS returns only the newest 200 messages of a
  conversation. `GetEntityGraphAsync` takes a `limit` (1 to 1000; NAMS's
  default is 250).
- **`Query.CypherAsync` pages its rows.** It takes an `offset`, and its
  result carries `Offset`, `HasMore` and `NextOffset`: NAMS returns at most
  1000 rows per call, and none past row 10,000.
- **An exception type per REST failure.** A REST call throws
  `BadRequestException` (400), `InvalidLimitException` (400 `invalid_limit`, a
  `BadRequestException` with `Max`), `ConflictException` (409),
  `UnprocessableEntityException` (422), `ExternalDatabaseException` (424),
  `RateLimitException` (429) or `ServiceUnavailableException` (503), each a
  `TransportException`, and `ForbiddenException` (403), an
  `AuthenticationException`. A 404 still throws `NotFoundException`.
- **`TransportException.Code` and `RetryAfter`.** `Code` is the NAMS error
  code, read from a body's `code` field or else its `error` field. `RetryAfter`
  is a `Retry-After` header given in seconds.
- **`AuthenticationException.StatusCode` and `ResponseBody`.**
- **REST retries a request NAMS refused before acting.** A 409
  `database_busy`, a 429 `rate_limited`, or a 503 `writes_paused` or
  `user_partition_not_ready`, with `Retry-After` is sent again after that wait,
  POST included. A wait longer than `MaxRetryWait` (default 120 seconds) fails
  at once with `RetryAfter` set. A 429 with another code, a 5xx, or a refusal
  without `Retry-After` is not retried, whatever the method.
- **REST retries a GET, PUT or DELETE that timed out or lost its
  connection**, after 0.5s and then 1s. A POST is not, because NAMS may have
  acted on it.
- **`MemoryClientOptions.MaxRetries` and `MaxRetryWait`.** `MaxRetries`
  (default 2) bounds the retries above, and 0 turns them off. Cancelling the
  call's `CancellationToken` stops the wait before a retry.
- **`Entity.Resolution` reports a merge by `AddEntityAsync`.** When NAMS
  merges the name onto an existing entity, `AddEntityAsync` returns that
  entity, read with `GetEntityAsync`, with `Resolution` (an `EntityResolution`:
  `Outcome` `"merged"`, `MergedInto`, `Confidence`) set; when that entity is
  gone, the name and type sent under its id. It returned an entity with only an
  id before. `Resolution` is null after any other answer, and on the bridge
  transport.
- **REST: `LongTerm.GetEntityByNameAsync` works.** It sends
  `GET /v1/entities/by-name` and returns the best of NAMS's matches, or null
  when none matches. It threw `NotSupportedException` on REST before. NAMS
  matches as its resolver does: case, punctuation and corporate suffixes are
  ignored, aliases count, and one name can match entities of several types.
- **`Auth.RotateApiKeyAsync(keyId)`** mints a key with the label and scopes
  of the key `keyId`, revokes that key, and returns the new key with its
  plaintext.

- **Where an observation or a reflection comes from, and a relationship's
  direction, on REST.** `Observation.SourceMsgIds` names the messages an
  observation was made from, `Reflection.SourceObsIds` the observations a
  reflection was made from, and `Reflection.SupersededById` the reflection
  that replaced it. `EntityRelationshipRef.Direction` is `"out"` or `"in"`.
  The hosted service sends no window, so `Observation.WindowStart` and
  `WindowEnd` stay null on REST.
- **REST: `Reasoning.GetToolStatsAsync(toolName)`** reads each tool's
  counters from `GET /v1/reasoning/tools/stats`, most-called first, with the
  tool name sent as `toolName`. It threw `NotSupportedException` on REST. The
  bridge still sends `get_tool_stats`.
- **`ToolStats.LastUsedAt`** is when the tool was last called. NAMS sends
  it; it is null on the bridge transport.
- **`MemoryClient.Skills`**, a namespace for the skills that NAMS distills
  from a workspace's memory: `GetCapabilitiesAsync`, `GenerateAsync`,
  `GetRunAsync`, `ListAsync`, `GetAsync`, `ReviewAsync`, `PublishAsync`,
  `DeleteAsync`, `ListPublishedAsync`, `DownloadAsync`, `VerifyAsync`,
  `ExplainProvenanceAsync`, `GetDriftAsync` and `GetGovernanceAsync`, with
  `SkillScope`, `SkillScopeType`, `SkillProcedureFormat` and
  `SkillReviewDecision`; `DownloadAsync` returns the zip's bytes. They are
  REST only: the bridge transport throws `NotSupportedException` before any
  request.
- **`Skills.PreviewEditAsync`, `Skills.CommitEditAsync` and
  `Skills.ExtractSubprocedureAsync`**: check an edit of a skill's procedure
  without changing it (`SkillEditPreview`), queue a run that applies it as a
  new version for review, and queue a run that lifts steps into a
  sub-procedure skill. An edit is a list of `SkillEditOp`. REST only.
- **`MemoryClient.Workspace`**, a namespace for workspace administration:
  `CreateAsync`, `ListAsync`, `GetAsync`, `RenameAsync`, `DeleteAsync`,
  `ProvisionAsync`, `ReprovisionAsync`, `ListArchivesAsync`,
  `ListMembersAsync`, `InviteMemberAsync`, `RemoveMemberAsync`,
  `ListInvitationsAsync`, `RevokeInvitationAsync`, `ListMyInvitationsAsync`,
  `AcceptInvitationAsync`, `DeclineInvitationAsync`, `LeaveAsync`,
  `GetDatabaseAsync`, `SwitchDatabaseAsync`, `TestDatabaseConnectionAsync`,
  `RevealDatabaseCredentialsAsync`, `GetResolutionConfigAsync`,
  `SetResolutionConfigAsync`, `GetRelationsConfigAsync` and
  `SetRelationsConfigAsync`, in `Neo4j.Nams.Workspaces`, with their models
  (`Workspace`, `ProvisionResult`, `WorkspaceMember`, `WorkspaceInvitation`,
  `MemberInvite`, `DatabaseConfig`, `DatabaseConnectionInput`,
  `ResolutionConfig`, `RelationsConfig` and others) and the `InviteRole` and
  `DatabaseMode` enums. Most need a user token, which the client sends as it
  sends an API key, from `ApiKey` or `TokenProvider`; NAMS refuses an API key
  with `ForbiddenException`. `CreateAsync`, `ListAsync`,
  `ListMyInvitationsAsync`, `AcceptInvitationAsync`, `DeclineInvitationAsync`
  and `LeaveAsync` act on the caller and send no `X-Workspace-Id`. On REST,
  `InviteMemberAsync` without exactly one of `email` and `userId`, and a switch
  to an external database without its connection, throw
  `ValidationException` before any request. They are REST only: the bridge
  transport throws `NotSupportedException` before any request.

### Changed

- **REST: `LongTerm.UpdateEntityAsync` returns the entity of NAMS's answer**
  to `PUT /v1/entities/{id}`, and no longer reads it with a GET afterwards. It
  needs NAMS 2.4.1.
- **REST: `ClearAllDataAsync` deletes all memory of the workspace.** It sends
  `DELETE /v1/memory/all`, again while NAMS answers `incomplete`, until NAMS
  answers `deleted`. Each round can take up to about a minute, so its request
  times out after 60 seconds, or after `MemoryClientOptions.Timeout` when that
  is longer. It sent nothing on REST before. The ontology, settings, members
  and API keys stay. The bridge still sends `clear_all_data`.
- **A REST failure's message gives the service's code and text.** It reads
  `<method> failed: HTTP <status>: <code>: <text>`, where it ended at the
  status before; a text equal to the code is not repeated. A 401 or 403 from a
  call reads the same way instead of `Auth failed: <status>`, and a 404's
  `NotFoundException` instead of the raw response body. `ConnectAsync` and the
  bridge transport keep their messages.
- **The `RestTransport` and `AuthenticationException` constructors take more
  optional parameters.** Source that calls them compiles unchanged; a library
  built against an earlier version must be rebuilt.

- **The NuGet package carries the README**, and links the repository and
  the C# SDK's directory, so nuget.org shows them. Its description names the
  Neo4j Agent Memory Service (NAMS).

### Fixed

- **The README's quick start connects to the hosted service,**
  `https://memory.neo4jlabs.com/v1`, with an API key. It named a
  non-production host.
- **REST: `SearchMessagesAsync` with a `threshold` works against NAMS.** NAMS
  takes no threshold and answers a search that sends one with 400 `unknown
  field: threshold`. The REST transport no longer sends it, and drops each
  result scored below the threshold instead; a result without a score, such
  as a text match, is kept. The bridge transport still sends the threshold.
- **REST: `SearchMessagesAsync` without a `sessionId` searches every
  conversation.** It threw a `TransportException` for the missing path param
  before any request; it now sends `POST /v1/messages/search` with the query
  and limit, and keeps the results at or above the threshold, as a search of
  one conversation does.
- **REST: `RecordToolCallAsync` works.** It sent `arguments` and `result`,
  which NAMS does not read, and no `input`, so NAMS refused every call with a
  400. It now sends the arguments as their JSON text in `input`, and `result`
  in `output`: a string as it is, and any other value as its JSON text. The
  bridge transport sends what it sent before.
- **REST: `Auth.RefreshAccessTokenAsync` works.** It sent the refresh token as
  `refreshToken`, which NAMS refuses with a 400, and read the access token
  from `access_token`, where NAMS sends `token`. A refresh token that NAMS
  refuses, such as one from an MCP OAuth grant, throws
  `AuthenticationException`.
- **REST `AddEntityAsync` sends only the fields that NAMS declares.** It sent
  the type a second time, as `entityType`.
- **REST: response fields are read under the names that NAMS sends.** A
  message's `Timestamp` was empty in every method that returns messages, and
  is now read from `createdAt`. `GetEntityAsync` relationships had an empty
  `Type`, now read from `relationshipType`. `GetEntityHistoryAsync` mentions
  had an empty `Timestamp`, now read from `createdAt`. `GetEntityGraphAsync`
  edges had an empty `Source` and `Target`, now read from `sourceId` and
  `targetId`.
