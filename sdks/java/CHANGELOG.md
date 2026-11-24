# Changelog

All notable changes to the `com.neo4jlabs:neo4j-nams` Maven artifact are
documented in this file. The format is based on
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/) and this project
follows [Semantic Versioning](https://semver.org).

## [Unreleased]

### Breaking

- **`longTerm().getEntityGraph` takes a `GetEntityGraph`**: its limit, user
  ID, type and creation times. `getEntityGraph(userId)` and
  `getEntityGraph(limit, userId)` are removed: write
  `getEntityGraph(new GetEntityGraph(userId))` and
  `getEntityGraph(new GetEntityGraph(limit, userId))`. `EntityGraph.truncated()`
  is the `truncated` that the service sends, where the client computed it
  from the limit. On the bridge any part of the request fails with
  `NotSupportedException` without a request. See
  [ADR 0060](docs/adr/0060-page-entities-by-cursor-filter-the-graph-and-count-entities-over-rest.md).
- **`Entity` gains `confidence` and `sourceStage`**, with `getConfidence()`
  and `getSourceStage()`, which changes its canonical constructor; the
  constructors of six and of four components stay. Both are null for an
  Entity added without extraction, which the service sends as null, and on
  the bridge.
- **`ListEntities` gains `sort`, `order`, `cursor`, `from` and `to`**, which
  changes its canonical constructor; `ListEntities(type, limit, userId)`
  stays.
- **`LongTermMemory` has new abstract methods**, `countEntities` and
  `getEntityGraph(GetEntityGraph)`.
- **`longTerm().addRelationship` takes a `NewRelationship`**, the record of
  `bulkAddRelationships`, and sends its confidence, which NAMS stores and
  returns. `addRelationship(sourceId, targetId, type, properties, userId)`
  is removed: write `addRelationship(new NewRelationship(sourceId, targetId,
  type, confidence, properties, userId))`, with a null confidence for NAMS's
  1. A confidence of 0 or below or above 1, which NAMS refuses with its 400,
  and NaN or an infinity, which JSON cannot carry, throw
  `IllegalArgumentException` before the method returns a future, on both
  transports. On the bridge a
  confidence fails with `NotSupportedException` without a request: the TCK
  bridge protocol's `add_relationship` has no field for it. See
  [ADR 0059](docs/adr/0059-send-a-relationships-confidence-when-it-is-added.md)
  and
  [ADR 0061](docs/adr/0061-refuse-a-relationships-confidence-outside-the-services-range.md).
- **`OntologyClient` has new abstract methods**, `listPendingTypes()`,
  `listPendingTypes(ontologyId)` and `mapPendingType`. See
  [ADR 0058](docs/adr/0058-list-and-map-pending-types-over-rest.md).
- **`LongTermMemory` has new abstract methods**, `bulkAddEntities`,
  `bulkAddRelationships` and `expandGraph`, and **`NewEntity` gains
  `properties`**, which changes its canonical constructor;
  `NewEntity(name, type, description, userId)` stays. See
  [ADR 0056](docs/adr/0056-add-entities-and-relationships-in-bulk-and-expand-the-graph-over-rest.md).
- **`longTerm().getRelatedEntities` returns a `RelatedEntityList`**, of
  `RelatedEntity` records (the `Entity` and its hop count) and `truncated`,
  where it returned a `List<Entity>`. `getRelatedEntities(UUID)` and
  `getRelatedEntities(UUID, String, int)` are replaced by
  `getRelatedEntities(RelatedEntityLookup)`, whose only constructor takes the
  limit and the user ID too: write
  `getRelatedEntities(new RelatedEntityLookup(id, type, depth, null, null))`.
  On the bridge the hop count is empty, `truncated` is false, and a limit
  fails with `NotSupportedException` without a request. See
  [ADR 0055](docs/adr/0055-read-related-entities-over-rest-with-their-hop-counts.md).
- **The `skills()` operations return records**, with the fields that the
  pinned spec now declares for each answer, where they returned a
  `Map<String, Object>`: `SkillCapabilities`, `GenerateSkillResult`,
  `SkillRun`, `List<SkillSummary>` from `list()`, `SkillDetail`,
  `ReviewSkillResult`, `PublishSkillResult`, `DeleteSkillResult`,
  `PublishedSkills`, `SkillVerification`, `SkillProvenance`,
  `SkillDriftReport` and `SkillGovernance`. `SkillsClient` has new abstract
  methods, `previewEdit`, `commitEdit` and `extractSubprocedure`. See
  [ADR 0054](docs/adr/0054-type-skills-results-and-catch-up-ontology-and-workspace-answers.md).
- **`OntologyVersion` loses `semverTag`, `DatabaseConnection` loses
  `expiresAt`, and `DatabaseConnections` loses `ro`**, which NAMS never sent;
  their canonical constructors change. `DatabaseSwitch` gains `retry` and
  `message`, and `ResolutionConfig` gains `corefMerge` and `vectorOverfetch`,
  which change theirs too.
- **`OntologyClient` has a new abstract method, `getVersion`, and
  `WorkspaceClient` one, `reprovision(String)`**; `reprovision()` delegates
  to it.

- **`ReasoningMemory` has new abstract methods**:
  `startTrace(UUID, NewReasoningTrace)`, `getSimilarTraces(TraceSearch)`,
  `searchSteps(StepSearch)` and `linkTraceToMessage(UUID, UUID)`.
  `startTrace(UUID, String)` and `getSimilarTraces(String, int, boolean,
  String)` are now default methods that delegate to the new ones, so a custom
  implementation of the interface implements those instead.
- **`NewAgentStep`, `NewToolCall` and `TraceCompletion` have new record
  components** (see Added). Their earlier constructors stay; a record pattern
  that deconstructs one names the new components.
- **`deleteUserMemory` sends its call again while the service answers
  `incomplete`**, and returns a `UserMemoryDeletion` of the user ID and a
  `UserMemoryCounts`, the counts that the service reports, added up over the
  calls. `UserMemoryDeletion.complete()` is removed: when the future
  completes, the user's memory is deleted.
- **`EntitySearch`, `NewEntity`, `ListEntities`, `MessageSearch` and
  `ListTraces` take a `userId` component**, and their constructors without one
  are removed: pass null for every user's memory. `Entity` gains a `userId`
  component after `resolution`; its constructors without `resolution` stay.
- **Every overload of an operation whose NAMS route takes a user takes a user
  ID**, so a call names its user, or passes null, where it is written. The
  overloads without one are removed: `searchEntities(String)`,
  `getEntityByName(String)`, `listEntities()`, `getEntity(UUID)`,
  `getEntityHistory(UUID)`, `getEntityGraph()`, `getEntityGraph(int)`,
  `addRelationship` without a user, `searchMessages(String)`, `listTraces()`,
  `getSimilarTraces(String)` and `getSimilarTraces(String, int, boolean)`, with
  the constructors `ListConversations(int)` and `CreateConversation()`.
- **A blank user ID throws `IllegalArgumentException`**, before any request,
  on both transports. `ListConversations` read a blank user ID as absent,
  which listed every user's Conversations. `CreateConversation` is unchanged.
- **A user ID on the bridge transport fails with `NotSupportedException`**,
  before any request, on every operation but `createConversation`: the TCK
  bridge protocol gives no other Bridge Method a user. `listConversations`
  sent its user ID to the bridge.
- **The paging and filter options that only NAMS takes fail with
  `NotSupportedException` on the bridge transport**, before any request: a
  `ListConversations` cursor, a `ListTraces` offset, a `cypher` offset above
  0, the limit of `getEntityGraph(int, String)`, and the type of an
  `EntitySearch` or an `EntityLookup`. The TCK bridge protocol has no field
  for them. The bridge left the cursor, the offsets and the limit out, and
  sent the type. The REST transport sends them as before. See ADR 0053.
- **The artifact is now `com.neo4jlabs:neo4j-nams`, in the package
  `com.neo4jlabs.nams`.** It was `org.neo4j:agent-memory-client`, in
  `org.neo4j.agentmemory`, up to 0.1.1. The client's `System.Logger` names
  follow the package.
- **The operations are grouped into the namespaces of the other SDKs.**
  `MemoryClient` returns `shortTerm()`, `longTerm()`, `reasoning()`, `query()`
  and `auth()`, with the methods and names of the TypeScript, Python, Go, C#
  and R clients, next to `connect()`, `close()` and `clearAllData()`. The flat
  operations are removed; `deleteUserMemory` stays on the client.
- **The hosted reasoning types have the names that the other SDKs use.**
  `ReasoningStep` is `AgentStep`, `ReasoningTrace` `ConversationTrace`,
  `ReasoningStepExplanation` `AgentStepExplanation`, and `NewReasoningStep`
  `NewAgentStep`.
- **The LangChain4j HTTP transport is removed.** It could not send PUT and lost
  the headers of every non-2xx response. A LangChain4j application supplies a
  JDK `HttpClient` through `jdkHttpClient(...)` or a Spring client.
- **A custom `HttpTransport` receives PUT**, with a `ByteArrayBody`, as well
  as GET, POST and DELETE.
- **`Entity` has a `resolution` component**, so its canonical constructor
  takes seven arguments. The six- and four-argument constructors remain.
- **API keys follow the NAMS key model.** `NewApiKey` is a label, an
  `ApiKeyCategory`, `WORKSPACE` or `ADMIN`, a workspace ID and
  `allowProvision`, and no scopes: NAMS sets a key's scopes from its
  category. A workspace key needs a workspace ID; NAMS refuses a workspace ID
  and `allowProvision` for an admin key. `listApiKeys()` and
  `revealApiKey(keyId)` no longer take a workspace ID. `ApiKey` gains
  `category` and `revokedAt`. The key operations fail with
  `NotSupportedException` on the bridge transport, before any request: the
  TCK bridge protocol has no API-key methods.
- **`auth().refreshAccessToken` fails with `NotSupportedException` on the
  bridge transport, before any request.** The TCK bridge protocol has no
  refresh method, and a bridge answered the `refresh_access_token` that it
  sent with HTTP 404. REST is unchanged.
- **`shortTerm().listConversations` returns a `ConversationPage`**, with
  `conversations()` and `nextCursor()`. `ListConversations` takes the cursor
  as its third component; the constructor of the limit and the user stays.
- **`longTerm().listEntities` returns an `EntityPage`**, with `entities()` and
  the `nextCursor()` that the service sends, null when there are no more;
  pass it as the cursor of the next `ListEntities`. The service sets it
  whenever the page is full, so the page after a full last one is empty.
  `EntityList` is removed. See
  [ADR 0060](docs/adr/0060-page-entities-by-cursor-filter-the-graph-and-count-entities-over-rest.md).
- **`reasoning().listTraces` returns a `TracePage`**, with `traces()` and
  `hasMore()`, one page per call. `ListTraces` takes an `offset` as its third
  component, and its `limit` is an `Integer` that is not sent when null,
  where it was an `int` that defaulted to 100: over REST the page holds the
  service's default of 20, and the service refuses a limit outside 1 to 100.
  The service pages this read by offset, with no cursor: read the next page
  from the offset plus the traces read while `hasMore()` is true. On the
  bridge an offset fails with `NotSupportedException`, and `hasMore()` is
  false. ADR 0044 records this.
- **`ConversationHistory`, `EntityGraph` and `CypherResult` have more record
  components** (`truncated`; `offset`, `hasMore` and `nextOffset`). Their
  earlier constructors stay. `QueryConsole.cypher(String, Map)` is a default
  method that delegates to the new `cypher(String, Map, int)`, so a custom
  implementation of the interface implements that one instead.

### Added

- **REST: `longTerm().countEntities(userId)`** counts the Entities in the
  workspace, or in one user's memory, from `GET /v1/entities/count`, leaving
  out those merged into another. A blank user ID throws
  `IllegalArgumentException`; on the bridge the future fails with
  `NotSupportedException` without a request.
- **REST: `ListEntities` sorts, orders, pages and bounds the listing.** Its
  `sort` is an `EntitySort` (`NAME`, `TYPE`, `CONFIDENCE`, or the service's
  default `UPDATED_AT`), and the service lists only the Entities that have a
  value for it; its `order` is a `SortOrder` (`ASC`, or the service's default
  `DESC`); `from` and `to` are `Instant`s, sent in UTC, that keep the Entities
  created at or after, and at or before, them. `GetEntityGraph` takes a
  type, compared without regard to case (`__other__` for the types that the
  active Ontology does not declare), and the same creation times. On the
  bridge each fails with `NotSupportedException` without a request.
- **REST: `reviews()`, the entity-resolution review queue.** `list(ListReviews)` returns one `ReviewPage` of
  `GET /v1/reviews`, with its `ReviewPair`s and `truncated` when the service returned as many as the limit (50 when
  none is given). `getStats()` returns the queue's `ReviewStats`. `decide(DecideReview)` confirms, rejects, redirects
  (`ReviewAction.MERGE_INTO`) or skips one pair and returns a `ReviewDecision`; `reopen(sourceId, targetId)` puts it
  back in the queue, reversing a merge, and returns a `ReopenedReview`. Both compute the pair's `pairId` as the
  service does. On the bridge each fails with `NotSupportedException` before any request. The types are in the new
  `com.neo4jlabs.nams.review` package. `MemoryClient` gains the abstract `reviews()` method, which another
  implementation must add. See [ADR 0057](docs/adr/0057-work-the-entity-resolution-review-queue-over-rest.md).

- **REST: `ontology().listPendingTypes()` and
  `listPendingTypes(ontologyId)`** list the types that extraction met and the
  Ontology did not declare, the most often seen first, as `PendingType`
  records: those met under the workspace's active version, with
  `GET /v1/ontologies/pending-types`, or under any version of one Ontology,
  with `GET /v1/ontologies/{id}/pending-types`; a blank Ontology ID throws
  `IllegalArgumentException`. A status is the string that the service sends: pending, review, rejected or mapped, and one that the
  service adds reads as it is.
- **REST: `ontology().mapPendingType(ontologyId, pendingTypeId, target)`**
  maps a pending type to an entity type that the Ontology declares, with
  `POST /v1/ontologies/{id}/pending-types/{ptId}/map`: the service stores a
  new revision, with the type's label as an extraction alias of the target,
  and the future completes with it as an `OntologyVersion`. The revision is
  not active until `activate` binds it. The three operations are REST only:
  on the bridge transport their future fails with `NotSupportedException`
  before any request.
- **REST: `longTerm().bulkAddEntities(entities)`** creates up to 100 Entities
  with `POST /v1/entities/bulk`, in order, each resolved against those before
  it, and each `NewEntity` with its own user ID. The `BulkEntitiesResult`
  holds the counts of Entities created, merged, queued for review and failed,
  and one `BulkEntityOutcome` per Entity sent, by index: its identity and
  resolution (with the Entity it was merged into, or queued against), or the
  error that the service reports for an Entity it did not write. The service
  writes the others and answers 200, so the future completes normally. A
  longer or empty list fails with the service's 400,
  `BadRequestException`.
- **REST: `longTerm().bulkAddRelationships(relationships)`** creates up to
  100 relationships with `POST /v1/relationships/bulk`. A `NewRelationship`
  has the two Entities, the type, an optional confidence, the properties and
  its own user ID. The `BulkRelationshipsResult` holds the counts of
  relationships created, reasserted and failed, and one
  `BulkRelationshipOutcome` per relationship sent, with its identity or its
  error. A confidence that `addRelationship` refuses throws
  `IllegalArgumentException` for the whole call before the method returns a
  future, on both transports. See
  [ADR 0061](docs/adr/0061-refuse-a-relationships-confidence-outside-the-services-range.md).
- **REST: `longTerm().expandGraph(expansion)`** reads the neighbourhood of a
  node of any memory label with `POST /v1/graph/expand`. A `GraphExpansion`
  has the node, the loaded nodes, an optional depth (1 through 3; another
  throws `IllegalArgumentException` before a future is returned) and an
  optional user ID. The `ExpandedGraph` holds the new neighbours as
  `ExpandedNode` records (identity, labels, and the properties as the service
  stores them), the relationships among them, the node and the loaded nodes
  as `ExpandedEdge` records, and `truncated`, `total` and `shown`, since the
  service returns 200 new neighbours at most.
- **`addEntity` sends a `NewEntity`'s properties**, with their keys as
  written. On the bridge, properties fail the future with
  `NotSupportedException` without a request.
- The three methods are REST only: on the bridge the future fails with
  `NotSupportedException` without a request. A blank user ID on a
  `NewRelationship` or a `GraphExpansion` throws `IllegalArgumentException`.
- **REST: `longTerm().getRelatedEntities`** walks the relationships between
  Entities from one Entity, in both directions, with
  `GET /v1/entities/{id}/related`. `RelatedEntityLookup` takes the
  relationship type, the depth (1 through 3 on REST; another throws
  `IllegalArgumentException` before the method returns a future), a limit
  and a user ID. The Entities come nearest first, each with its hop count,
  and `truncated` tells that the service reached more. An unknown Entity, or
  one outside the user's memory, fails the future with the service's 404 as a
  `MemoryServiceException`.
- **REST: `skills().previewEdit`, `commitEdit` and `extractSubprocedure`**
  check an edit of a Skill's procedure without changing it, queue a run that
  applies it as a new version for review, and queue a run that lifts steps
  into a sub-procedure Skill. An edit is a list of `SkillEditOp`.
- **REST: `ontology().getVersion(ontologyId, revision)`** reads one revision
  of an Ontology, with its schema, from
  `GET /v1/ontologies/{id}/versions/{revision}`.
- **`DatabaseSwitch.retry()` and `message()`.** A switch to a managed
  database that is still starting answers 202 with `retry` and status
  `provisioning`: the workspace is already managed, and `provision()`
  continues the work.
- **`ResolutionConfig.corefMerge()` and `vectorOverfetch()`**, read from NAMS
  and sent by `setResolutionConfig`, with their withers.
- **`workspace().reprovision(restoreFromArchive)`** restores a snapshot, as
  `provision(restoreFromArchive)` does.
- **`client.workspace()`**, a namespace for workspace administration, in the
  new `com.neo4jlabs.nams.workspace` package: `create`, `list`, `get`,
  `rename`, `delete`, `provision`, `reprovision`, `listArchives`,
  `listMembers`, `inviteMember`, `removeMember`, `listInvitations`,
  `revokeInvitation`, `listMyInvitations`, `acceptInvitation`,
  `declineInvitation`, `leave`, `getDatabase`, `switchDatabase`,
  `testDatabaseConnection`, `revealDatabaseCredentials`,
  `getResolutionConfig`, `setResolutionConfig`, `getRelationsConfig` and
  `setRelationsConfig`, with their records (`Workspace`, `ProvisionResult`,
  `WorkspaceMember`, `WorkspaceInvitation`, `NewInvitation`, `MemberInvite`,
  `DatabaseConfig`, `ExternalDatabase`, `ResolutionConfig`,
  `RelationsConfig` and others) and the `InviteRole` and `DatabaseMode`
  enums. Most need a user token; NAMS refuses an API key with
  `ForbiddenException`. `create`, `list`, `listMyInvitations`,
  `acceptInvitation`, `declineInvitation` and `leave` act on the caller and
  send no `X-Workspace-Id`. On REST, a switch to an external database without
  its connection fails with `IllegalArgumentException` before any request,
  and a `NewInvitation` needs exactly one of an email and a user identity.
  They are REST only: the bridge transport fails each with
  `NotSupportedException` before any request. See ADR 0052.
- **`MemoryClientConfiguration.Builder.tokenProvider(TokenProvider)`**
  supplies the REST transport's bearer token, such as a user token, in place
  of the API key. The REST transport asks the `TokenProvider` before each
  request and each retry; with one, the REST API needs no API key. A
  provider that fails, or answers a null or blank token, fails the operation
  with `MemoryClientException` before any request. The bridge transport sends
  the API key.
- **`reasoning().searchSteps(StepSearch)`** sends
  `POST /reasoning/steps/search` and returns the Reasoning Steps like the
  query as `StepMatch` values: each step read as a trace reads its steps, with
  its score and its trace's task, outcome and success beside it. The service
  ranks the steps by similarity when its embedding service answers, and
  otherwise matches the text of their thought, action and observation. A
  `StepSearch` sends only the limit (1 to 50, the service's default 10),
  success filter, minimum score and user ID that it is given; with a user ID,
  only the Reasoning Steps of that user's Conversations are searched, and a
  blank one throws `IllegalArgumentException`. REST only: the bridge fails
  with `NotSupportedException` before any request.
- **`reasoning().linkTraceToMessage(traceId, messageId)`** sends
  `PUT /reasoning/traces/{traceId}/message`: it records the message that
  started a Reasoning Trace that was started before the message was known.
  REST only.
- **Traces, steps and Tool Calls take the parts that only the hosted service
  takes.** `startTrace(sessionId, NewReasoningTrace)` takes metadata and the
  triggering message; `NewAgentStep` takes the Reasoning Trace to record the
  Agent Step under, as its next step, and metadata; `NewToolCall` and its
  builder take the triggering message and the touched Entities;
  `TraceCompletion` takes an error kind, metrics and the related Entities;
  `getSimilarTraces(TraceSearch)` takes a minimum score and a Session, which
  REST sends as `conversationId`, and a user ID, as
  `getSimilarTraces(task, limit, successOnly, userId)` does. A metric that is null, NaN or infinite
  makes `TraceCompletion` throw `IllegalArgumentException`. The TCK bridge
  protocol has no field for any of them, so the bridge fails with
  `NotSupportedException`, before any request, when one is given. See
  [ADR 0051](docs/adr/0051-carry-the-reasoning-parts-that-only-nams-takes-and-search-steps-over-rest.md).
- **`AgentStep` has `traceId()` and `stepNumber()`** on REST, from
  `recordStep`, `listSteps` and `getTraceByConversation`, for an Agent Step
  recorded under a Reasoning Trace.
- **`reasoning().listTraces` works on REST.** It sends
  `GET /reasoning/traces` with the session as `conversationId`, and reads each
  trace with its steps and their Tool Calls, as `getTraceWithSteps` does; it
  failed with `NotSupportedException` before. The service sends no Tool Call
  output in the list, so a listed Tool Call has none. The bridge still posts
  `list_traces`. ADR 0044 records this.
- **A user ID on every operation whose NAMS route takes one**: the
  `userId` component of `EntitySearch`, `NewEntity`, `ListEntities`,
  `MessageSearch` and `ListTraces`, `getEntityByName(EntityLookup)`, which also takes a type,
  and a trailing `String userId` on `getEntity`, `getEntityHistory`,
  `getEntityGraph`, `addRelationship` and `getSimilarTraces`. A read with a user returns only that user's memory, so
  shared Entities are left out; a read without one returns every user's
  memory and the shared one. `Entity.userId()` is the user whose memory holds
  the Entity, and null for a shared one. `searchMessages` with a session and a
  user sends `POST /messages/search` with both, since the session's route
  takes no user. An `addEntity` with a user that the service merges reads the
  merged Entity in that user's memory. ADR 0050 records it.
- **`shortTerm().getExtractionStatus(conversationId)`** reads where entity
  extraction stands for each Message of a Conversation, oldest first: an
  `ExtractionStatus` with `messages`, each a `MessageExtractionStatus` (`id`,
  `role`, `status`, `lastRunAt`, `attempts`, `error`), and `summary`, the
  number of Messages in each state as the service names it. `status` is an
  `ExtractionState` (`PENDING`, `PROCESSING`, `DONE`, `ERROR`, `SKIPPED`), or
  null for a state this client does not know. It sends
  `GET /conversations/{id}/extraction-status`. On the bridge transport, whose
  protocol has no such method, it fails with `NotSupportedException` before
  any request. ADR 0047 records this.
- **`shortTerm().deleteConversation(conversationId, ConversationPurge.EXTRACTED)`**
  also removes what was extracted only from the Conversation: its Entities
  and their aliases, and the relationships between them. It sends
  `DELETE /conversations/{id}?purge=extracted` and completes with the
  `PurgeCounts` (`entities`, `relationships`, `aliases`) that the service
  removed. `deleteConversation(conversationId)` is unchanged and keeps the
  Entities. Only the delete that removes the Conversation can purge. On the
  bridge transport, whose `delete_conversation` takes no purge, a purge fails
  with `NotSupportedException` before any request. ADR 0047 records this.
- **`reasoning().getTraceWithSteps` works on REST.** It sends
  `GET /reasoning/traces/{traceId}` and reads the trace with its steps in step
  order, each with its Tool Calls in time order; it failed with
  `NotSupportedException` before. A trace the service does not find (404) is
  an empty `Optional`, as on the bridge, which still posts
  `get_trace_with_steps`. A step's `reasoning`, `actionTaken` and `result` are
  its `thought`, `action` and `observation`, and its Conversation is its
  `sessionId`. ADR 0043 records this.
- **A trace and its steps carry every field NAMS returns.** `ReasoningTrace`
  gains `userId`, `errorKind`, `metrics`, `metadata`, `score` and `updatedAt`,
  and `ReasoningStep` gains `sessionId`, `metadata` and `createdAt`, with
  optional views for the nullable ones; the bridge leaves them null or empty.
  `metrics` and `metadata` keep their keys and the service's order. The
  constructors without them remain. A record pattern over either type needs
  the new components. REST Tool Calls read from `explainStep`,
  `getTraceByConversation` and `getTraceWithSteps` carry their `error`.
- **`reasoning().addStep` works on REST.** It sends `POST /reasoning/steps`
  with the trace as `traceId` and the thought, action and observation as
  `reasoning`, `actionTaken` and `result`, and reads the step the service
  returns, numbered in its trace; it failed with `NotSupportedException`
  before. The service requires a thought and an action, so on REST a step
  without either, or with either empty, throws `IllegalArgumentException`
  before any request. The bridge still posts `add_step` as it is. ADR 0041
  records this.
- **REST: `reasoning().getSimilarTraces`** sends
  `POST /reasoning/traces/similar` with the task as `query`, and `limit` and
  `successOnly`, and reads the traces the service finds, each with its steps
  and their Tool Calls; it failed with `NotSupportedException` before. The
  service takes a limit of 1 to 20 and refuses another with
  `InvalidLimitException`, and a Tool Call read from a search has no output.
  The bridge still posts `get_similar_traces`. ADR 0045 records this.
- **`reasoning().completeTrace` works on REST.** It sends
  `POST /reasoning/traces/{traceId}/complete` with the outcome and success of
  the `TraceCompletion`, and reads the completed trace the service returns; it
  failed with `NotSupportedException` before. Without either it still marks
  the trace complete. The bridge still posts `complete_trace`. ADR 0042
  records this.
- **`MemoryClientConfiguration.Builder.workspaceId(String)` names the
  workspace that an Admin API key acts on**, read from `MEMORY_WORKSPACE_ID`
  when the builder sets none; `MemoryClientConfiguration.workspaceId()`
  returns it. The REST transport sends it as `X-Workspace-Id` on every request
  but those of `auth()`, which act on the account; the bridge transport sends
  none. A Workspace API key needs none, and the service refuses another
  workspace with 403. An explicit blank workspace fails `build()`. ADR 0046.
- **REST: `connect()` fails with `BadRequestException` when the service
  answers 400**, as it does for an Admin key without a workspace
  (`workspace_id required`). It passed before, and the next operation failed.
- **REST: `client.ontology()`**, an `OntologyClient` for the Ontologies that
  extraction validates against: `list`, `get`, `getActive`, `cloneTemplate`,
  `create`, `update`, `activate`, `delete`, `importDocument`, `diff`,
  `migrate` and `getMigration`, with the records of
  the `com.neo4jlabs.nams.ontology` package. On the bridge transport each
  operation fails with `NotSupportedException` before any request: the TCK
  bridge protocol has no ontology methods. See ADR 0048.
- **`reasoning().startTrace` works on REST.** It sends
  `POST /reasoning/traces` with the session as `conversationId` and the task,
  and reads the trace the service returns; it failed with
  `NotSupportedException` before. The bridge still posts `start_trace`.
  ADR 0037 records this.
- **`Relationship` reports `predicate`, `confidence` and `created`**, as NAMS
  returns them from `longTerm().addRelationship` on REST: `predicate` is the
  type as written when NAMS stored the relationship under its fallback type,
  and `created` is false when NAMS re-asserted one that already existed. Each
  has an `Optional` view (`getPredicate()`, `getConfidence()`,
  `getCreated()`). The bridge transport leaves the three null. The canonical
  constructor takes seven arguments; the four-argument constructor remains.
- **REST: `longTerm().mergeDuplicateEntities`** sends `POST
  /entities/{sourceId}/merge` and returns the Entity that remains, which NAMS
  may have resolved from the target. With a canonical name it then names that
  Entity with `PUT /entities/{id}`. It is two requests, not one transaction:
  when the PUT fails, the merge has happened, and the call fails with the
  PUT's error. It needs NAMS 2.4.1, which returns the entity from both
  requests. It failed with `NotSupportedException` on REST ([ADR
  0040](docs/adr/0040-merge-duplicate-entities-over-rest.md)).
- **REST: reads that NAMS cuts off say so.** `ConversationHistory.truncated()`,
  `EntityList.truncated()` and `EntityGraph.truncated()` are true when NAMS
  returned as many items as the limit, or its default when none is sent (50
  Messages, 50 Entities, 250 nodes), so there may be more. NAMS returns only
  the newest 200 Messages of a Conversation. `getEntityGraph(int limit)` sends
  a limit. The bridge transport reports false.
- **`query().cypher(cypher, params, offset)` pages the rows.** The result
  carries `offset()`, `hasMore()` and `nextOffset()`: NAMS returns at most
  1000 rows per call, and none past row 10,000.
- **A bridge transport.** `MemoryClient.create` picks the protocol from the
  base URL, as the other SDKs do: REST when a path segment is `v` followed by
  digits, the TCK bridge protocol otherwise. `transportMode(AUTO, REST,
  BRIDGE)` on the configuration builder overrides the choice. An operation
  that only NAMS has fails on the bridge transport with
  `NotSupportedException` before any request.
- **`longTerm().updateEntity` and `setEntityFeedback` over REST.** They used
  to fail with `NotSupportedException`.
- **An exception type per REST failure.** A 400, 401, 403, 409, 422, 424, 429
  or 503 fails with its own subclass of `MemoryServiceException`:
  `BadRequestException` (`InvalidLimitException`, with `max()`, for
  `invalid_limit`), `AuthenticationException`, `ForbiddenException` (an
  `AuthenticationException`), `ConflictException`,
  `UnprocessableEntityException`, `ExternalDatabaseException`,
  `RateLimitException` and `ServiceUnavailableException`. A 404, a 500 and
  every bridge failure stay a plain `MemoryServiceException`, which is now
  sealed rather than final.
- **`code()` and `retryAfter()` on a REST failure.** `code()` is the NAMS
  error code; `retryAfter()` is a `Retry-After` header given in seconds, and
  an HTTP date counts as absent.
- **REST retries a request NAMS refused before acting.** A 409
  `database_busy`, a 429 `rate_limited`, or a 503 `writes_paused` or
  `user_partition_not_ready`, with `Retry-After` is sent again after that wait,
  POST included, unless the wait exceeds `maxRetryWait` (default 120
  seconds). No 5xx is retried.
- **REST retries a GET, PUT or DELETE that failed with an I/O error or a
  timeout**, after 0.5s and then 1s. A POST is not, because NAMS may have
  acted on it.
- **The `maxRetries` and `maxRetryWait` configuration options.** `maxRetries`
  (default 2) bounds the retries above. Cancelling an operation's future stops
  further attempts.
- **`Entity.getResolution()` reports a merge by `longTerm().addEntity`.**
  When NAMS merges the name onto an existing Entity, the Entity that
  `addEntity` returns, read with `getEntity`, carries an `EntityResolution`
  (`outcome` `merged`, `mergedInto`, `confidence`). It is empty after any
  other answer, and on the bridge transport.
- **`auth().rotateApiKey(keyId)`** mints a key with the label and scopes of
  the key `keyId`, revokes that key, and returns the new key with its
  plaintext.

- **Where an observation or a reflection comes from, and a relationship's
  direction.** `Observation.sourceMsgIds()` names the messages an observation
  was made from, `Reflection.sourceObsIds()` the observations a reflection was
  made from, and `Reflection.supersededById()` the reflection that replaced
  it, or null. The lists are empty when the service names none.
  `EntityRelationship.direction()` is `"out"`, `"in"` or null. The REST
  transport reads them; the bridge leaves them empty. Each record's earlier constructor
  remains, but a record pattern needs the new component.
- **REST: `reasoning().getToolStats([toolName])`** reads each tool's counters
  from `GET /v1/reasoning/tools/stats`, most-called first, with `toolName`
  sent when given. It failed with `NotSupportedException` on REST. The bridge
  still posts `get_tool_stats`.
- **`ToolStats.lastUsedAt()`** is when the tool was last called, with
  `getLastUsedAt()` as its optional view. NAMS sends it; it is null on the
  bridge transport. The record's constructor takes it as a seventh argument.
- **`MemoryClient.skills()`**, a namespace for the Skills that NAMS distills
  from a workspace's memory: `getCapabilities`, `generate`, `getRun`, `list`,
  `get`, `review`, `publish`, `delete`, `listPublished`, `download`, `verify`,
  `explainProvenance`, `getDrift` and `getGovernance`, in the new
  `com.neo4jlabs.nams.skill` package with `SkillScope`, `GenerateSkill`,
  `SkillProcedureFormat` and `SkillReviewDecision`. Each returns the JSON
  object that NAMS sends as an immutable `Map<String, Object>`, because the
  pinned spec declares no fields for these responses; `download` returns the
  zip's bytes. They are REST only: on the bridge transport each fails with
  `NotSupportedException` before any request. `MemoryClient` gains the
  abstract `skills()` method, which another implementation must add. See
  [ADR 0049](docs/adr/0049-manage-skills-on-rest-only-as-nams-returns-them.md).

### Changed

- **REST: `longTerm().updateEntity` returns the Entity of NAMS's answer** to
  `PUT /entities/{id}`, and no longer reads it with a GET afterwards. It needs
  NAMS 2.4.1.
- **REST: `clearAllData()` deletes all memory of the workspace.** It sends
  `DELETE /memory/all`, again while the service answers `incomplete`, until it
  answers `deleted`. Each round can take up to about a minute, so a request
  timeout below 60 seconds on a supplied HTTP client can fail it; the default JDK
  client sets none. It sent nothing on REST before. The ontology, settings,
  members and API keys stay. The bridge still posts `clear_all_data`.
- **A REST failure's message gives the service's code and text.** It reads
  `<operation> failed: HTTP <status>: <code>: <text>`, leaving out the code
  and text when the body has neither. A bridge failure's keeps
  `<operation> failed with HTTP <status>`.
- **The await default is 300 seconds**, up from 30.
- **Releases are published to Maven Central from the shared `vX.Y.Z` tag**,
  which replaces `java-vX.Y.Z`.

### Fixed

- **The bridge transport reads metadata that is not a string as its JSON
  text** (`0.87` as `"0.87"`), where it failed with
  `ResponseDecodingException`. The TCK reference bridge adds a search's
  similarity to each result's metadata as a number, so `searchMessages`
  failed against it. Metadata stays `Map<String, String>`, as NAMS stores it.
- **When the Entity that NAMS merged a new one into is gone, `addEntity`
  returns the type as sent**, where it was lowercased, as the other SDKs do.
