# Changelog

All notable changes to the Go module
`github.com/neo4j-labs/project-nams-integrations/sdks/go` are documented in
this file. The format is based on
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/) and this project
follows [Semantic Versioning](https://semver.org).

## [Unreleased]

### Breaking

- **`LongTerm.GetRelatedEntities` returns a `*RelatedEntityList`**, not a
  `[]BaseEntity`: `Entities` and `Truncated`, each entity a `RelatedEntity`
  that embeds `BaseEntity` and adds `Hops`. On the bridge transport
  `Truncated` is false and `Hops` is 0, and `WithRelatedLimit` fails with
  `*NotSupportedError` before any request. `GetRelatedEntitiesOption` is an
  interface, and `WithRelType` still returns it. `WithDepth` returns a
  `DepthOption`, which `GetRelatedEntities` and `ExpandGraph` take.

- **The Skills methods return typed results**, with the fields that the
  pinned spec now declares for each response: `*SkillCapabilities`,
  `*GenerateSkillResult`, `*SkillRun`, `*SkillDetail`, `*ReviewSkillResult`,
  `*PublishSkillResult`, `*DeleteSkillResult`, `*PublishedSkills`,
  `*SkillVerification`, `*SkillProvenance`, `*SkillDriftReport` and
  `*SkillGovernance`. A number that NAMS sends as null is a nil pointer, and
  a string or list is empty. `Skills.List` returns `[]SkillSummary`, not
  `{"skills": ...}`, and `PublishedSkills.Schema` is the manifest's
  `$schema`. `SkillsResponse` is removed.
- **`OntologyVersion.SemverTag`, `DatabaseConnection.ExpiresAt` and
  `DatabaseConnections.RO` are removed.** NAMS never sent them, and its spec
  no longer declares them.

- **`Reasoning.GetSimilarTraces` takes a `SimilarTracesInput`**, with `Task`,
  `Limit`, `SuccessOnly`, and the new `MinScore` and `SessionID`, where it
  took the task, the limit and success-only as arguments:
  `GetSimilarTraces(ctx, task, 5, true)` is
  `GetSimilarTraces(ctx, nams.SimilarTracesInput{Task: task, Limit: 5, SuccessOnly: true})`.
  A `Limit` of 0 still asks for 5.
- **`AgentStep` has new fields** (see Added). A composite literal that builds
  one without field names no longer compiles; name the fields.
- **The option types are interfaces.** `AddEntityOption`,
  `AddRelationshipOption`, `GetEntityGraphOption`, `SearchMessagesOption`,
  `ListConversationsOption` and `ListTracesOption` were function types; each
  `With…` option still returns its type, so a call that passes options
  compiles as before.
- **A user on the bridge transport fails with `*NotSupportedError`**, before
  any request, on every method but `ShortTerm.CreateConversation`: the TCK
  bridge protocol gives no other method a user.
- **The paging and filter options that only NAMS takes fail with
  `*NotSupportedError` on the bridge transport**, before any request, where
  the bridge sent them: `WithCursor` on `ShortTerm.ListConversations`,
  `WithTracesOffset` on `Reasoning.ListTraces`, `WithEntityType` on
  `LongTerm.GetEntityByName`, `WithGraphLimit` on `LongTerm.GetEntityGraph`,
  and an `Offset` above 0 on `Query.Cypher`. The TCK bridge protocol has no
  field for them. The REST transport sends them as before.
- **`ShortTerm.DeleteConversation` returns a `*DeleteConversationResult`**
  with the error, and takes `DeleteConversationOption`s. `WithPurge(PurgeExtracted)`
  also removes what was extracted only from the conversation: its entities
  and their aliases, and the relationships between them. It sends
  `purge=extracted`, and `Purged` holds the `PurgeCounts` (`Entities`,
  `Relationships`, `Aliases`) that NAMS removed; without a purge `Purged` is
  nil and the entities stay. Only the delete that removes the conversation can
  purge. On the bridge transport, whose `delete_conversation` takes no purge,
  a purge fails with a `*NotSupportedError` before any request.
- **`ShortTerm.ListConversations` returns one page**, a `*ConversationPage`
  with `Conversations` and `NextCursor`. Pass `NextCursor` to the new
  `WithCursor` option to read the next page; it is empty on the last one.
- **`LongTerm.ListEntities` returns one page**, an `*EntityPage` with
  `Entities` and `NextCursor`. NAMS returns at most `limit` entities (50 by
  default, 200 at most); pass `NextCursor` to `WithCursor` to read the next
  page. NAMS sets it whenever the page is full, so the page after a full last
  one is empty; it is empty when there are no more, and on the bridge
  transport. `WithCursor` returns a `CursorOption`, which `ListConversations`
  and `ListEntities` take.
- **`Reasoning.ListTraces` returns one page**, a `*TracePage` with `Traces`
  and `HasMore`, and takes the new `WithTracesOffset` option. It sends no
  limit unless `WithTracesLimit` sets one, where it sent 100: on REST the
  page holds NAMS's default of 20, and NAMS refuses a limit outside 1 to 100
  with a 400, `WithTracesLimit(0)` included. NAMS pages by offset, with no
  cursor: read the next page from the offset plus the traces read while
  `HasMore` is true. On the bridge `HasMore` is false.
- **The MCP handler is removed.** `Client.MCPHandler`, `MCPTools`,
  `MCPDispatch` and `MCPToolDefinition` gave an application's own LLM a copy
  of 12 memory tools, with inputs that differ from the hosted tools. Connect
  agents to the hosted NAMS MCP server at `https://memory.neo4jlabs.com/mcp`
  instead.
- **`AuthenticationError` has `StatusCode` and `Body` fields.** A composite
  literal that builds it without field names, such as
  `AuthenticationError{MemoryError{...}}`, no longer compiles; name the field:
  `AuthenticationError{MemoryError: MemoryError{...}}`.
- **`ReasoningTrace`, `ReasoningStep` and `ToolCall` have new fields** (see
  Added). A composite literal that builds one without field names no longer
  compiles; name the fields.
- **REST: user data keeps its keys in both directions.** The REST transport
  maps the fields of each operation by the names in the pinned spec, and no
  longer converts every key between snake_case and camelCase. Conversation and
  message metadata and Cypher `Params` are sent as written, so a metadata key
  `source_app` is stored as `source_app` and a query that uses `$user_id` gets
  its parameter. Metadata and Cypher `Rows` come back as stored, so a key
  `traceId` reads back as `traceId`, not `trace_id`. Metadata that an earlier
  version stored with a multi-word key was stored in camelCase (`sourceApp`),
  and now reads back that way. Cypher `Stats` come back as NAMS sends them.
- **Each method with options takes an option type of its own.** The params
  structs had no exported fields and are unexported, and each `With…` option
  returns a named type:

  | Removed type | Option type | Options |
  | --- | --- | --- |
  | `AddMessageParams` | `AddMessageOption` | `WithMetadata` |
  | `GetConversationParams` | `GetConversationOption` | `WithLimit` |
  | `SearchMessagesParams` | `SearchMessagesOption` | `WithSessionID`, `WithSearchLimit`, `WithThreshold` |
  | `ListSessionsParams` | `ListSessionsOption` | `WithListLimit` |
  | `AddEntityParams` | `AddEntityOption` | `WithDescription` |
  | `AddPreferenceParams` | `AddPreferenceOption` | `WithContext` |
  | `SearchPrefsParams` | `SearchPreferencesOption` | `WithCategory`, `WithPrefsLimit` |
  | `RelatedParams` | `GetRelatedEntitiesOption` | `WithRelType`, `WithDepth` |
  | `AddStepParams` | `AddStepOption` | `WithThought`, `WithAction`, `WithObservation` |
  | `RecordToolCallParams` | `RecordToolCallOption` | `WithResult`, `WithStatus`, `WithDurationMs`, `WithError` |
  | `CompleteTraceParams` | `CompleteTraceOption` | `WithOutcome`, `WithSuccess` |
  | `ListTracesParams` | `ListTracesOption` | `WithTraceSessionID`, `WithTracesLimit` |

  A call such as `AddMessage(ctx, id, role, text, nams.WithMetadata(m))`
  compiles as before. Code that names the type, such as
  `[]func(*nams.AddMessageParams)`, names the option: `[]nams.AddMessageOption`.
- **`Config` is unexported.** No other package used it except through the
  `With…` options, which still set every field; an option written by hand as
  `func(c *nams.Config)` no longer compiles. `Option` keeps its name. The
  field docs are now on the options, such as `WithMaxRetries`.
- **`WithNamespace` is removed**, with `Config.Namespace`. Neither transport
  read it, so it had no effect.
- **Timestamps are `FlexTime`, not strings.** `APIKey.CreatedAt` and
  `EntityMention.Timestamp` are `FlexTime`, as `CreatedAt` is elsewhere.
  `Conversation.UpdatedAt`, `SessionInfo.UpdatedAt`, `Entity.UpdatedAt`,
  `Observation.WindowStart`, `Observation.WindowEnd` and `APIKey.ExpiresAt`
  are `*FlexTime`, nil when the service sends none. Read the time with
  `.Time`, such as `conv.UpdatedAt.Time.Format(time.RFC3339)`.
- **`AccessTokenPair.ExpiresIn` is an `*int`.** NAMS sends no lifetime with a
  refreshed token, so `RefreshAccessToken` leaves it nil on REST, where it was
  `0`.
- **Conversation and message metadata is `Metadata`, a `map[string]string`**,
  as NAMS stores it; NAMS answered 400 to any other value. `WithMetadata`,
  `CreateConversationParams.Metadata`, `BulkMessageInput.Metadata`,
  `Message.Metadata` and `Conversation.Metadata` take it, and a map literal
  of strings converts to it. A value that is not a string read back, which
  only the TCK reference bridge sends, is its JSON text (`0.87` as `"0.87"`).
- **API keys follow the NAMS key model.** `CreateAPIKeyInput` has a
  `Category`, `APIKeyCategoryWorkspace` or `APIKeyCategoryAdmin`, and an
  `AllowProvision` field, and no `Scopes`: NAMS sets a key's scopes from its
  category. A workspace key needs `WorkspaceID`; NAMS refuses `WorkspaceID`
  and `AllowProvision` for an admin key. `ListAPIKeys(ctx)` and
  `RevealAPIKey(ctx, keyID)` no longer take a workspace ID, which NAMS has no
  parameter for: the list holds the caller's keys of every workspace. On
  REST, `Scopes` is read from the comma-separated string that NAMS sends.
  `APIKey` gains `Category` and `RevokedAt`. The key methods return a
  `*NotSupportedError` on the bridge transport, before any request: the TCK
  bridge protocol has no API-key methods.
- **`Auth.RefreshAccessToken` returns a `*NotSupportedError` on the bridge
  transport, before any request.** The TCK bridge protocol has no refresh
  method, and a bridge answered the `refresh_access_token` that it sent with
  a 404. REST is unchanged.

### Added

- **REST: `LongTerm.CountEntities(ctx, opts...)`** returns the number of
  entities in the workspace, or in one user's memory with `WithUserID`, from
  `GET /v1/entities/count`; an entity merged into another is not counted.
  The bridge transport fails with `*NotSupportedError` before any request.
- **REST: `LongTerm.ListEntities` takes `WithEntitySort`, `WithSortOrder`,
  `WithCursor`, `WithFrom` and `WithTo`.** `WithEntitySort` takes an
  `EntitySort` (`EntitySortName`, `EntitySortType`, `EntitySortConfidence`,
  or NAMS's default `EntitySortUpdatedAt`), and NAMS lists only the entities
  that have a value for it; `WithSortOrder` takes a `SortOrder` (`SortAsc`, or
  NAMS's default `SortDesc`). `WithFrom` and `WithTo` take a `time.Time`,
  sent as RFC 3339 in UTC, and keep the entities created at or after, and at
  or before, it; they return a `CreatedOption`, which `ListEntities` and
  `GetEntityGraph` take. The bridge transport fails with
  `*NotSupportedError` for each before any request.
- **REST: `LongTerm.GetEntityGraph` takes `WithEntityType`, `WithFrom` and
  `WithTo`**; `WithEntityType("__other__")` keeps the entities whose type
  the active ontology does not declare. `EntityGraph.Truncated` is the
  `truncated` that NAMS sends, where the SDK computed it from the limit. The
  bridge transport fails with `*NotSupportedError` for each before any
  request.
- **REST: `LongTerm.SearchEntities` takes `WithEntityType`**, and sends the
  type, which NAMS compares without regard to case. It sent no type before.
  `WithEntityType` returns an `EntityTypeOption`, which `GetEntityByName`
  and `SearchEntities` take. The bridge transport fails with
  `*NotSupportedError` for a type before any request: the TCK bridge
  protocol's `search_entities` has no field for it.
- **REST: `LongTerm.AddRelationship` takes `WithConfidence`**, the
  relationship's confidence, which NAMS stores and returns, above 0 and at
  most 1. NAMS takes 1 without it. One of 0 or below or above 1, which NAMS
  refuses with its 400, and NaN or an infinity, which JSON cannot carry, fail
  with `*ValidationError` before any request. The bridge transport fails with
  `*NotSupportedError` for a confidence before any request: the TCK bridge
  protocol's `add_relationship` has no field for it.
- **REST: `Client.Reviews`, the entity-resolution review queue.**
  `Reviews.List(ctx, opts...)` returns one `*ReviewPage` of
  `GET /v1/reviews`, with `WithReviewStatus`, `WithReviewBand`,
  `WithReviewLimit` and `WithReviewOffset`: its `ReviewPair`s, and
  `Truncated` when NAMS returned as many as the limit (50 when none is
  given). `Reviews.GetStats(ctx)` returns the queue's `*ReviewStats`.
  `Reviews.Decide(ctx, sourceID, targetID, action, opts...)` confirms,
  rejects, redirects (`ReviewMergeInto`) or skips one pair, with
  `WithMergeInto`, `WithResolvedType` and `WithSkipReason`, and returns a
  `*ReviewDecision`; `Reviews.Reopen(ctx, sourceID, targetID)` puts it back
  in the queue, reversing a merge, and returns a `*ReopenedReview`. Both
  compute the pair's pairId as NAMS does. The bridge transport returns a
  `*NotSupportedError` for each before any request.
- **REST: `Ontology.ListPendingTypes(ctx, opts...)`** lists the types that
  extraction met and the ontology did not declare, the most often seen
  first, as `PendingType` values (`ID`, `Label`, `Status`, `Count`,
  `VersionID`, `FirstSeenEntityID`, `FirstSeenAt`). Without options it reads
  `GET /v1/ontologies/pending-types`, the types met under the workspace's
  active version; with `WithPendingTypesOntologyID(id)` it reads
  `GET /v1/ontologies/{id}/pending-types`, those met under any version of
  that ontology, and a blank id fails with `*ValidationError` before any
  request. `Status` is the string that NAMS sends: pending, review, rejected
  or mapped, and a status that NAMS adds reads as it is.
- **REST: `Ontology.MapPendingType(ctx, ontologyID, pendingTypeID, target)`**
  maps a pending type to an entity type that the ontology declares, with
  `POST /v1/ontologies/{id}/pending-types/{ptId}/map`: NAMS stores a new
  revision, with the type's label as an extraction alias of `target`, and
  returns it as an `*OntologyVersion`. The revision is not active until
  `Ontology.Activate` binds it. Both methods are REST only: the bridge
  transport returns a `*NotSupportedError` before any request.
- **REST: `LongTerm.BulkAddEntities(ctx, entities)`** creates up to 100
  entities with `POST /v1/entities/bulk`, in order, each resolved against
  those before it. Each `NewEntity` has `Name`, `Type`, `Description`,
  `Properties` and its own `UserID`. The `*BulkEntitiesResult` counts the
  entities created, merged, queued for review and failed, and has one
  `BulkEntityOutcome` per entity sent, by `Index`: its `ID` and `Resolution`
  (with `MergedInto` or `DuplicateOf`), or the `Error` that NAMS reports for
  an entity it did not write. NAMS writes the others and answers 200, so a
  failed entity is not an error. A longer or empty list fails with NAMS's
  400, `ErrBadRequest`.
- **REST: `LongTerm.BulkAddRelationships(ctx, relationships)`** creates up to
  100 relationships with `POST /v1/relationships/bulk`. Each
  `NewRelationship` has `SourceID`, `TargetID`, `RelationshipType`,
  `Confidence`, `Properties` and its own `UserID`. The
  `*BulkRelationshipsResult` counts the relationships created, reasserted and
  failed, and has one `BulkRelationshipOutcome` per relationship sent, with
  its `ID` or its `Error`. A `Confidence` that `AddRelationship` refuses
  fails the whole call with `*ValidationError`, before any request.
- **REST: `LongTerm.ExpandGraph(ctx, nodeID, loadedIDs, opts...)`** reads the
  neighbourhood of a node of any memory label with `POST /v1/graph/expand`:
  the new neighbours, as `ExpandedNode` (`ID`, `Labels`, and its `Properties`
  as NAMS stores them), the relationships among them, the node and
  `loadedIDs`, as `ExpandedEdge`, and `Truncated`, `Total` and `Shown`, since
  NAMS returns 200 new neighbours at most. It takes `WithDepth`, 1 to 3
  (NAMS walks 1 hop when it is left out; another fails with
  `*ValidationError` before any request), and `WithUserID`.
- **`WithEntityProperties`** sends an entity's typed property values with
  `AddEntity`, with their keys as written. On the bridge transport it fails
  with `*NotSupportedError`, before any request.
- The bulk methods and `ExpandGraph` are REST only: the bridge transport fails
  with `*NotSupportedError` before any request. An item's `UserID` of
  whitespace only fails with `*ValidationError`; an empty one is a shared
  item.
- **REST: `LongTerm.GetRelatedEntities(ctx, entityID, opts...)`** walks the
  relationships between entities from one entity, in both directions, with
  `GET /v1/entities/{id}/related`. It takes `WithRelType`, `WithDepth` (1 to
  3; another fails with `*ValidationError` before any request), the new
  `WithRelatedLimit` and `WithUserID`, and returns the entities nearest
  first, each with its `Hops`, and `Truncated` when NAMS reached more. An
  unknown entity, or one outside the user's memory, fails with NAMS's 404 as
  a `*TransportError`.
- **REST: `Ontology.GetVersion(ctx, ontologyID, revision)`** reads one
  revision of an ontology, with its document, from
  `GET /v1/ontologies/{id}/versions/{revision}`. REST only.
- **`DatabaseSwitch.Retry` and `Message`.** A switch to a managed database
  that is still starting answers 202 with `Retry` and `Status`
  `provisioning`: the workspace is already managed, and `Workspace.Provision`
  continues the work.
- **`ResolutionConfig.CorefMerge` and `VectorOverfetch`**, read from NAMS and
  sent by `Workspace.SetResolutionConfig`.
- **`Workspace.Reprovision` takes `WithRestoreFromArchive`**, as `Provision`
  does.
- **`Reasoning.SearchSteps(ctx, SearchStepsInput, opts...)`** sends
  `POST /v1/reasoning/steps/search` and returns the steps like the query as
  `StepMatch` values: each step as a trace returns it, with its `Score` and
  its trace's `Task`, `Outcome` and `Success` beside it. NAMS ranks the steps
  by similarity when its embedding service answers, and otherwise matches the
  text of their thought, action and observation. `Limit` (1 to 50, NAMS's
  default 10), `SuccessOnly` and `MinScore` are sent only when set, and
  `WithUserID` keeps only the steps of that user's conversations. REST only:
  the bridge transport returns a `*NotSupportedError` before any request.
- **`Reasoning.LinkTraceToMessage(ctx, traceID, messageID)`** sends
  `PUT /v1/reasoning/traces/{traceId}/message`: it records the message that
  started a trace that was started before the message was known. REST only.
- **Traces, steps and tool calls take the fields that only NAMS takes.**
  `StartTrace` takes `WithTraceMetadata` and `WithTriggeredByMessageID`;
  `RecordStepInput` has `TraceID`, which records the step as the trace's next
  step, and `Metadata`; `RecordToolCall` takes `WithMessageID` and
  `WithTouchedEntityIDs`; `CompleteTrace` takes `WithErrorKind`, `WithMetrics`
  and `WithRelatedEntityIDs`; `SimilarTracesInput` has `MinScore` and
  `SessionID`. A metric that is NaN or infinite returns a `*ValidationError`
  before any request. The TCK bridge protocol has no field for any of them,
  so the bridge transport returns a `*NotSupportedError`, before any request,
  when one is set.
- **`AgentStep` has `TraceID` and `StepNumber`** on REST, from `RecordStep`,
  `ListSteps` and `GetTraceByConversation`, for a step recorded under a trace.
- **`Reasoning.ListTraces` works on REST.** It sends
  `GET /v1/reasoning/traces` with the session id as `conversationId`, and
  reads each trace with its steps and their tool calls, as
  `GetTraceWithSteps` does; it returned a `*NotSupportedError` before. NAMS
  sends no tool output in the list, so a listed tool call's `Output` is
  empty. The bridge still sends `list_traces`.
- **`WithUserID(userID)` on every method whose NAMS operation takes a user**:
  `ShortTerm.ListConversations` and `SearchMessages`, `LongTerm.AddEntity`,
  `SearchEntities`, `GetEntityByName`, `ListEntities`, `GetEntity`,
  `GetEntityHistory`, `GetEntityGraph` and `AddRelationship`, and
  `Reasoning.GetSimilarTraces` and `ListTraces`. `SearchEntities`,
  `GetEntityByName`, `ListEntities`, `GetEntity`, `GetEntityHistory` and
  `GetSimilarTraces` take options for it. A read with a user returns only that
  user's memory, so shared entities are left out; a read without one returns
  every user's memory and the shared one. `Entity.UserID` is the user whose
  memory holds the entity, and empty on a shared one. `SearchMessages` with a
  session and a user sends `POST /v1/messages/search` with both, since the
  session's route takes no user. An `AddEntity` with a user that NAMS merges
  reads the merged entity in that user's memory. A blank user, empty or
  whitespace only, fails with `*ValidationError` before any request, on both
  transports. REST only.
- **`WithEntityType(t)` for `LongTerm.GetEntityByName`**, which keeps the
  matches of that type.
- **`Client.DeleteUserMemory(ctx, userID)`** deletes one user's memory: the
  conversations created with that user, with everything they own, and the
  entities in that user's memory. It sends `DELETE /v1/memory` again while
  NAMS answers `incomplete`, and returns a `*UserMemoryDeletion`, whose
  `Deleted` adds up what every call deleted. Each call can take up to about a
  minute, so its request times out after a minute, or after the
  `WithTimeout` timeout when that is longer. REST only: it fails with
  `*NotSupportedError` on the bridge.
- **`ShortTerm.GetExtractionStatus(ctx, conversationID)`** reads where entity
  extraction stands for each of the conversation's messages, oldest first: an
  `*ExtractionStatus` with `Messages`, each a `MessageExtractionStatus` (`ID`,
  `Role`, `Status`, `LastRunAt`, `Attempts`, `Error`), and `Summary`, the
  number of messages in each state. `Status` is an `ExtractionState`:
  `ExtractionPending`, `ExtractionProcessing`, `ExtractionDone`,
  `ExtractionError` or `ExtractionSkipped`. It sends
  `GET /v1/conversations/{id}/extraction-status`. The bridge transport fails
  with a `*NotSupportedError` before any request, since the bridge protocol
  has no such method.
- **`Reasoning.GetTraceWithSteps` works on REST.** It sends
  `GET /v1/reasoning/traces/{traceId}` and reads the trace with its steps in
  step order, each with its tool calls in time order; it returned a
  `*NotSupportedError` before. A trace NAMS does not find (404) is a nil
  trace and a nil error, as on the bridge, which still sends
  `get_trace_with_steps`. A step's `reasoning`, `actionTaken` and `result`
  are its `Thought`, `Action` and `Observation`, and its conversation is its
  `SessionID`.
- **A trace, its steps and their tool calls carry every field NAMS returns.**
  `ReasoningTrace` gains `UserID`, `ErrorKind`, `Metrics`, `Metadata`,
  `Score` and `UpdatedAt`; `ReasoningStep` gains `SessionID`, `Metadata` and
  `CreatedAt`; `ToolCall` gains `Input` and `Output`, the text that NAMS
  stores as it is, and `CreatedAt`, which `ExplainStep` and
  `GetTraceByConversation` now read too. They are empty on the bridge transport, and `Arguments`
  and `Result` on REST. `Metrics` and `Metadata` keep their keys as written.
- **`Reasoning.AddStep` works on REST.** It sends `POST /v1/reasoning/steps`
  with the trace ID as `traceId` and the thought, action and observation as
  `reasoning`, `actionTaken` and `result`, and reads the step NAMS returns,
  numbered in its trace; it returned a `*NotSupportedError` before. NAMS
  requires a thought and an action, so on REST a step without `WithThought`
  or `WithAction`, or with either empty, fails with the new
  `*ValidationError` before any request. The bridge still sends `add_step` as
  it is.
- **REST: `Reasoning.GetSimilarTraces`** sends
  `POST /v1/reasoning/traces/similar` with the task as `query`, and `limit`
  and `successOnly`, and reads the traces NAMS finds, each with its steps and
  their tool calls. It returned a `*NotSupportedError` on REST. NAMS takes a
  `limit` of 1 to 20 and refuses another with `ErrInvalidLimit`. The bridge
  still sends `get_similar_traces`.
- **`Reasoning.CompleteTrace` works on REST.** It sends
  `POST /v1/reasoning/traces/{traceId}/complete` with the outcome and success
  that `WithOutcome` and `WithSuccess` set, and reads the completed trace NAMS
  returns; it returned a `*NotSupportedError` before. Without either option it
  still marks the trace complete. The bridge still sends `complete_trace`.
- **`WithWorkspaceID` names the workspace that an account-wide (admin) API
  key acts on**, read from `MEMORY_WORKSPACE_ID` without the option. The REST
  transport sends it as `X-Workspace-Id` on every request but those of
  `Client.Auth`, which act on the account; the bridge transport sends none. A
  workspace key needs none, and NAMS refuses another workspace with 403. An
  `X-Workspace-Id` set with `WithHeaders` wins.
- **REST: `Connect` returns a `*TransportError` that matches `ErrBadRequest`
  when NAMS answers 400**, as it does for an admin key without a workspace
  (`workspace_id required`). It returned nil before, and the next call failed.
- **REST: `Client.Ontology`**, the ontologies that extraction validates
  against: `List`, `Get`, `GetActive`, `CloneTemplate`, `Create`,
  `Update`, `Activate`, `Delete`, `ImportDocument`, `Diff`, `Migrate` and
  `GetMigration`, with the types `OntologySummary`, `Ontology`,
  `OntologyRecord`, `OntologyVersion`, `OntologyDocument`, `DomainInfo`,
  `EntityTypeDef`, `PropertyDef`, `RelationshipDef`, `ActiveOntology`,
  `OntologyInput`, `ImportDocumentInput`, `OntologyImportResult`,
  `ImportWarning`, `OntologyDiff`, `EntityTypeDiff`, `EntityTypeChange`,
  `TypeRename`, `RelationshipDiff`, `ModeChange`, `TypeMapping`,
  `MigrationSpec` and `MigrationJob`. On the bridge transport each method
  returns a `*NotSupportedError` before any request: the TCK bridge protocol
  has no ontology methods. `ImportDocument` without `Content` or `URL`
  returns a `*ValidationError` before any request.
- **`Reasoning.StartTrace` works on REST.** It sends
  `POST /v1/reasoning/traces` with the session ID as `conversationId` and the
  task, and reads the trace NAMS returns; it returned a `*NotSupportedError`
  before. The bridge still sends `start_trace`.
- **REST: `LongTerm.AddRelationship` sends `POST /v1/relationships`.** It
  failed with `NotSupportedError` on REST. A new `WithProperties` option sets
  the relationship's properties, which both transports send as they are. The
  `Relationship` has `Predicate`, `Confidence` and `Created`, as NAMS returns
  them: `Predicate` is the type as written when NAMS stored the relationship
  under its fallback type, and `Created` is false when NAMS re-asserted one
  that already existed. The bridge transport leaves the three unset.
- **REST: `LongTerm.MergeDuplicateEntities`** sends `POST
  /v1/entities/{id}/merge` and returns the entity that remains, which NAMS may
  have resolved from the target. With the new `WithCanonicalName` option it
  then names that entity with `PUT /v1/entities/{id}`. On the bridge the
  option sends `canonical_name`. It is two requests, not one transaction: when
  the PUT fails, the merge has happened, and the call returns the PUT's error.
  It needs NAMS 2.4.1, which returns the entity from both requests. It
  returned a `*NotSupportedError` on REST.
- **REST: reads that NAMS cuts off say so.** `Conversation.Truncated` (from
  `GetConversation`) and `EntityGraph.Truncated` are true when NAMS returned
  as many items as the limit, so there may be more. NAMS returns only the
  newest 200 messages of a conversation. `GetEntityGraph` takes a
  `WithGraphLimit` option (1 to 1000; NAMS's default is 250).
- **`Query.Cypher` pages its rows.** `CypherInput.Offset` sets the first row,
  and `CypherResult` carries `Offset`, `HasMore` and `NextOffset`: NAMS
  returns at most 1000 rows per call, and none past row 10,000.
- **Failure kinds for `errors.Is`.** A REST failure matches `ErrBadRequest`
  (400), `ErrInvalidLimit` (400 `invalid_limit`, also `ErrBadRequest`),
  `ErrForbidden` (403, on an `*AuthenticationError`), `ErrConflict` (409),
  `ErrUnprocessableEntity` (422), `ErrExternalDatabase` (424),
  `ErrRateLimited` (429) or `ErrServiceUnavailable` (503). `errors.As` with
  `*TransportError` and `*AuthenticationError` matches as before.
- **`TransportError` fields `Code`, `RetryAfter`, `Body` and `Max`.** `Code`
  is the NAMS error code, read from a body's `code` field or else its `error`
  field. `RetryAfter` is a `*time.Duration` from a `Retry-After` header given
  in seconds, nil otherwise. `Body` is the parsed response. `Max` is the
  largest limit the service accepts, for `invalid_limit`.
- **REST retries a request NAMS refused before acting.** A 409
  `database_busy`, a 429 `rate_limited`, or a 503 `writes_paused` or
  `user_partition_not_ready`, with `Retry-After` is sent again after that
  wait, POST included. A wait longer than `MaxRetryWait` (default 120s) fails
  at once with `RetryAfter` set. A 429 with another code, a 5xx, or a refusal
  without `Retry-After` is not retried, whatever the method.
- **REST retries a GET, PUT or DELETE that timed out or lost its
  connection**, after 0.5s and then 1s. A POST is not, because NAMS may have
  acted on it.
- **`WithMaxRetries` and `WithMaxRetryWait`.** `MaxRetries` (default 2) bounds
  the retries above, and 0 turns them off. Cancelling the call's context stops
  the wait before a retry.
- **`Entity.Resolution` reports a merge by `AddEntity`.** When NAMS merges
  the name onto an existing entity, `AddEntity` returns that entity, read with
  `GetEntity`, with `Resolution` (`Outcome` `"merged"`, `MergedInto`,
  `Confidence`) set; when that entity is gone, the name and type sent under its
  id. It returned an entity with only an id before. `Resolution` is nil after
  any other answer, and on the bridge transport.
- **REST: `LongTerm.GetEntityByName` works.** It sends
  `GET /v1/entities/by-name` and returns the best of NAMS's matches, or nil
  when none matches. It failed with `*NotSupportedError` on REST before. NAMS
  matches as its resolver does: case, punctuation and corporate suffixes are
  ignored, aliases count, and one name can match entities of several types.
- **`Auth.RotateAPIKey(ctx, keyID)`** mints a key with the label and scopes
  of the key `keyID`, revokes that key, and returns the new key with its
  plaintext.

- **Where an observation or a reflection comes from, and a relationship's
  direction, on REST.** `Observation.SourceMsgIDs` names the messages an
  observation was made from, `Reflection.SourceObsIDs` the observations a
  reflection was made from, and `Reflection.SupersededByID` the reflection
  that replaced it. `EntityRelationshipRef.Direction` is `"out"` or `"in"`.
  The hosted service sends no window, so `Observation.WindowStart` and
  `WindowEnd` stay nil on REST.
- **REST: `Reasoning.GetToolStats(ctx, toolName)`** reads each tool's
  counters from `GET /v1/reasoning/tools/stats`, most-called first, with a
  non-empty tool name sent as `toolName`. It returned a `*NotSupportedError`
  on REST. The bridge still sends `get_tool_stats`.
- **`ToolStats.LastUsedAt`** is when the tool was last called. NAMS sends
  it; it is nil on the bridge transport.
- **`Client.Skills`**, a namespace for the skills that NAMS distills from a
  workspace's memory: `GetCapabilities`, `Generate`, `GetRun`, `List`, `Get`,
  `Review`, `Publish`, `Delete`, `ListPublished`, `Download`, `Verify`,
  `ExplainProvenance`, `GetDrift` and `GetGovernance`, with `SkillScope`, its
  `SkillScopeType` constants and the options `WithSkillNameHint`,
  `WithSkillID`, `WithProcedureFormat`, `WithReviewFeedback` and
  `WithSkillVersion`; `Download` returns the zip's bytes. They are REST
  only: the bridge transport returns a `*NotSupportedError` before any
  request.
- **`Skills.PreviewEdit`, `Skills.CommitEdit` and
  `Skills.ExtractSubprocedure`**: check an edit of a skill's procedure without
  changing it (`*SkillEditPreview`), queue a run that applies it as a new
  version for review, and queue a run that lifts steps into a sub-procedure
  skill, named with `WithSubprocedureName`. An edit is a list of
  `SkillEditOp`. REST only.
- **`Client.Workspace`**, a namespace for workspace administration:
  `Create`, `List`, `Get`, `Rename`, `Delete`, `Provision`, `Reprovision`,
  `ListArchives`, `ListMembers`, `InviteMember`, `RemoveMember`,
  `ListInvitations`, `RevokeInvitation`, `ListMyInvitations`,
  `AcceptInvitation`, `DeclineInvitation`, `Leave`, `GetDatabase`,
  `SwitchDatabase`, `TestDatabaseConnection`, `RevealDatabaseCredentials`,
  `GetResolutionConfig`, `SetResolutionConfig`, `GetRelationsConfig` and
  `SetRelationsConfig`, with their types (`Workspace`, `ProvisionResult`,
  `WorkspaceMember`, `WorkspaceInvitation`, `InviteMemberInput`,
  `MemberInvite`, `DatabaseConfig`, `DatabaseConnectionInput`,
  `ResolutionConfig`, `RelationsConfig` and others), the `WorkspaceRole` and
  `DatabaseMode` constants, and the options `WithRestoreFromArchive` and
  `WithDatabaseConnection`. Most need a user token, which the client sends as
  it sends an API key, from `WithAPIKey` or `WithTokenProvider`; NAMS refuses
  an API key with 403 (`ErrForbidden`). `Create`, `List`,
  `ListMyInvitations`, `AcceptInvitation`, `DeclineInvitation` and `Leave` act
  on the caller and send no `X-Workspace-Id`. On REST, `InviteMember` without
  exactly one of `Email` and `UserID`, and a switch to an external database
  without `WithDatabaseConnection`, return a `*ValidationError` before any
  request. They are REST only: the bridge transport returns a
  `*NotSupportedError` before any request.

### Changed

- **REST: `LongTerm.UpdateEntity` returns the entity of NAMS's answer** to
  `PUT /v1/entities/{id}`, and no longer reads it with a GET afterwards. It
  needs NAMS 2.4.1.
- **REST: `ClearAllData` deletes all memory of the workspace.** It sends
  `DELETE /v1/memory/all`, again while NAMS answers `incomplete`, until NAMS
  answers `deleted`. Each round can take up to about a minute, so its request
  times out after 60 seconds, or after the `WithTimeout` timeout when that is
  longer. It sent nothing on REST before. The ontology, settings, members and
  API keys stay. The bridge still sends `clear_all_data`.
- **A REST failure's message gives the status and the service's code and
  text.** It reads `<method> failed: HTTP <status>: <code>: <text>`, for
  example `list_conversations failed: HTTP 409: database_unavailable: workspace
  database is unavailable`, where it was `<method> failed: <error>` before. A
  text equal to the code is not repeated, and a body with neither reads
  `<method> failed: HTTP <status>`. A 401 or 403 from a call reads the same way
  instead of `auth failed: <status>`; `Connect` and the bridge transport keep
  their messages.

### Fixed

- **The README's quick start connects to the hosted service,**
  `https://memory.neo4jlabs.com/v1`. It named a non-production host.
- **REST: `SearchMessages` with `WithThreshold` works against NAMS.** NAMS
  takes no threshold and answers a search that sends one with 400 `unknown
  field: threshold`. The REST transport no longer sends it, and drops each
  result scored below the threshold instead; a result without a score, such
  as a text match, is kept. The bridge transport still sends the threshold.
- **REST: `SearchMessages` without `WithSessionID` searches every
  conversation.** It failed with a missing path param error before any
  request; it now sends `POST /v1/messages/search` with the query and limit,
  and keeps the results at or above the threshold, as a search of one
  conversation does.
- **REST: `RecordToolCall` works.** It sent `arguments` and `result`, which
  NAMS does not read, and no `input`, so NAMS refused every call with a 400.
  It now sends the arguments as their JSON text in `input`, and the
  `WithResult` value in `output`: a string as it is, and any other value as
  its JSON text. The bridge transport sends what it sent before.
- **REST `AddEntity` sends only the fields that NAMS declares.** It sent the
  type a second time, as `entityType`.
- **REST: response fields are read under the names that NAMS sends.** A
  message's `Timestamp` was zero in every method that returns messages, and is
  now read from `createdAt`. `GetEntity` relationships had an empty `Type`,
  now read from `relationshipType`. `GetEntityHistory` mentions had a zero
  `Timestamp`, now read from `createdAt`. `GetEntityGraph` edges had an empty
  `Source` and `Target`, now read from `sourceId` and `targetId`.
- **`WithHeaders` copies the map it is given.** The client kept the
  caller's map, so a change to it after `New` changed the headers of later
  requests, and a change during a call was a data race.
- **REST: `Auth.RefreshAccessToken` works.** It sent the refresh token as
  `refreshToken`, which NAMS refuses with a 400, and read the access token
  from `access_token`, where NAMS sends `token`. A refresh token that NAMS
  refuses, such as one from an MCP OAuth grant, fails with an
  `*AuthenticationError`.
