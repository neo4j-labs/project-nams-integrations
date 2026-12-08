# Changelog

All notable changes to the `neo4j-nams` PyPI package are documented in this
file. The format is based on
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/) and this project
follows [Semantic Versioning](https://semver.org).

## [Unreleased]

### Breaking

- **`long_term.get_related_entities` returns a `RelatedEntityList`**, not a
  `list[Entity]`: `entities` and `truncated`, each entity a `RelatedEntity`
  with its `hops`. On the bridge transport `truncated` and `hops` are `None`,
  and a `limit` raises `NotSupportedError` before any request.

- **The Skills methods return typed dataclasses**, with the fields that the
  pinned spec now declares for each response, in snake_case:
  `SkillCapabilities`, `GenerateSkillResult`, `SkillRun`, `SkillDetail`,
  `ReviewSkillResult`, `PublishSkillResult`, `DeleteSkillResult`,
  `PublishedSkills`, `SkillVerification`, `SkillProvenance`,
  `SkillDriftReport` and `SkillGovernance`. A field that NAMS sends as null is
  `None`. `skills.list` returns a list of `SkillSummary`, not `{"skills"}`,
  and `PublishedSkills` names the manifest's `$schema` `schema`.
- **`OntologyVersion.semver_tag`, `DatabaseConnection.expires_at` and
  `DatabaseConnections.ro` are removed.** NAMS never sent them, and its spec
  no longer declares them.
- **`WorkspaceMember.role` is `str | None`.** NAMS sends no role for a
  membership stored without one.

- **A user on the bridge transport raises `NotSupportedError`**, before any
  request, on every method but `short_term.create_conversation`: the TCK
  bridge protocol gives no other method a user.
- **The paging and filter options that only NAMS takes raise
  `NotSupportedError` on the bridge transport**, before any request, where
  the bridge sent them: `cursor` on `short_term.list_conversations`, `type` on
  `long_term.search_entities` and `long_term.get_entity_by_name`, `limit` on
  `long_term.get_entity_graph`, `offset` on `reasoning.list_traces` and
  `offset` on `query.cypher`. The TCK bridge protocol has no field for them.
  The REST transport sends them as before.
- **The package is now `neo4j-nams`, imported as `neo4j_nams`.** It was
  `neo4j-agent-memory-client`, imported as `neo4j_agent_memory_client`.
- **REST: user data keeps its keys in both directions.** The REST transport
  maps the fields of each operation by the names in the pinned spec, and no
  longer converts every key between snake_case and camelCase. Conversation and
  message metadata and Cypher parameters are sent as written, and metadata and
  Cypher rows come back as stored. Cypher stats come back as NAMS sends them.
- **`AccessTokenPair.expires_in` is `int | None`.** NAMS sends no lifetime
  with a refreshed token, so `refresh_access_token` returns `None` for it on
  REST, where it returned `0`.
- **Conversation and message metadata holds strings only**, as NAMS stores
  it; NAMS answered 400 to any other value. The `metadata` of `add_message`,
  `create_conversation`, `BulkMessageInput`, `Message` and `Conversation` is
  `dict[str, str]`. A value that is not a string raises `ValidationError`,
  now exported from the package, before any request, on both transports, as
  does one in a message dict passed to `bulk_add_messages`. A value that is
  not a string read back, which only the TCK reference bridge sends, is its
  JSON text (`0.87` as `"0.87"`).
- **API keys follow the NAMS key model.** `auth.create_api_key(label,
  category, *, workspace_id=None, allow_provision=None)` takes a required
  `category`, `"workspace"` or `"admin"` (`ApiKeyCategory`); a workspace key
  needs `workspace_id`, and NAMS refuses `workspace_id` and `allow_provision`
  for an admin key. It no longer takes `scopes`: NAMS sets a key's scopes
  from its category. `list_api_keys()` and `reveal_api_key(key_id)` no longer
  take a workspace ID, which NAMS has no parameter for: the list holds the
  caller's keys of every workspace. On REST, `scopes` is read from the
  comma-separated string that NAMS sends. `ApiKey` gains `category` and
  `revoked_at`, and its `workspace_id` and `created_at` default to `None`.
  The key methods raise `NotSupportedError` on the bridge transport, before
  any request: the TCK bridge protocol has no API-key methods.
- **`auth.refresh_access_token` raises `NotSupportedError` on the bridge
  transport, before any request.** The TCK bridge protocol has no refresh
  method, and a bridge answered the `refresh_access_token` that it sent with
  a 404. REST is unchanged.
- **REST: a tool call carries NAMS's `input` and `output` as they are.**
  `ToolCall` gains `input`, `output` (the text that NAMS stores) and
  `created_at`. On REST, `result` is None: `reasoning.explain_step` and
  `reasoning.get_trace_by_conversation` put `output` in `result`. The bridge
  transport still fills `arguments` and `result`.
- **`short_term.list_conversations` returns one page**, a `ConversationPage`
  with `conversations` and `next_cursor`. Pass `next_cursor` as the new
  `cursor` argument to read the next page; it is None on the last one.
- **`long_term.list_entities` returns one page**, an `EntityPage` with
  `entities` and `next_cursor`. NAMS returns at most `limit` entities (50 by
  default, 200 at most); pass `next_cursor` as `cursor` to read the next page.
  NAMS sets it whenever the page is full, so the page after a full last one
  is empty; it is None when there are no more, and on the bridge transport.
- **`reasoning.list_traces` returns one page**, a `TracePage` with `traces`
  and `has_more`, and takes an `offset` argument. It sends no `limit` unless
  you pass one, where it sent 100: on REST the page holds NAMS's default of
  20, and NAMS refuses a `limit` outside 1 to 100 with a 400. NAMS pages by
  offset, with no cursor: read the next page from `offset` plus the traces
  read while `has_more` is true. On the bridge `has_more` is None.

### Added

- **REST: `long_term.count_entities(user_id=None)`** returns the number of
  entities in the workspace, or in one user's memory, from
  `GET /v1/entities/count`; an entity merged into another is not counted.
  The bridge transport raises `NotSupportedError` before any request.
- **REST: `long_term.list_entities` takes `sort`, `order`, `cursor`, `from_`
  and `to`.** `sort` is an `EntitySort` (`"name"`, `"type"`, `"confidence"`,
  or NAMS's default `"updatedAt"`), and NAMS lists only the entities that
  have a value for it; `order` is a `SortOrder` (`"asc"`, or NAMS's default
  `"desc"`). `from_` and `to` are datetimes that keep the entities created at
  or after, and at or before, them: an aware one is sent as RFC 3339 in UTC,
  and a naive one as written, which NAMS reads in the database's time zone.
  Any other value raises `ValidationError` before any request. The bridge
  transport raises `NotSupportedError` for each before any request.
- **REST: `long_term.get_entity_graph` takes `type`, `from_` and `to`**, read
  as `list_entities` reads them; `type="__other__"` keeps the entities whose
  type the active ontology does not declare. `EntityGraph.truncated` is the
  `truncated` that NAMS sends, where the SDK computed it from the limit. The
  bridge transport raises `NotSupportedError` for each before any request.
- **`EntityPage`, `EntitySort`, `SortOrder`, `EntityGraphNode` and
  `EntityGraphEdge`** are exported.
- **REST: `long_term.add_relationship(..., confidence=)`** sends the
  relationship's confidence, which NAMS stores and returns, above 0 and at
  most 1. NAMS takes 1 when it is `None`. One of 0 or below or above 1, which
  NAMS refuses with its 400, and NaN or an infinity, which JSON cannot carry,
  raise `ValidationError` before any request. The bridge transport raises
  `NotSupportedError` for a confidence before any request: the TCK bridge
  protocol's `add_relationship` has no field for it.
- **REST: `client.reviews`, the entity-resolution review queue.**
  `reviews.list(status=, band=, limit=, offset=)` returns one `ReviewPage`
  of `GET /v1/reviews`: its `ReviewPair`s, and `truncated` when NAMS
  returned as many as the limit (50 when none is given).
  `reviews.get_stats()` returns the queue's `ReviewStats`.
  `reviews.decide(source_id, target_id, action, merge_into=,
  resolved_type=, skip_reason=)` confirms, rejects, redirects
  (`merge_into`) or skips one pair and returns a `ReviewDecision`;
  `reviews.reopen(source_id, target_id)` puts it back in the queue,
  reversing a merge, and returns a `ReopenedReview`. Both compute the
  pair's `pairId` as NAMS does. The bridge transport raises
  `NotSupportedError` for each before any request.
- **REST: `ontology.list_pending_types(*, ontology_id=None)`** lists the
  types that extraction met and the ontology did not declare, the most often
  seen first, as `PendingType` values (`id`, `label`, `status`, `count`,
  `version_id`, `first_seen_entity_id`, `first_seen_at`). Without
  `ontology_id` it reads `GET /v1/ontologies/pending-types`, the types met
  under the workspace's active version; with it,
  `GET /v1/ontologies/{id}/pending-types`, those met under any version of
  that ontology, and a blank one raises `ValidationError` before any request.
  `status` is the string that NAMS sends: pending, review,
  rejected or mapped, and a status that NAMS adds reads as it is.
- **REST: `ontology.map_pending_type(ontology_id, pending_type_id, target)`**
  maps a pending type to an entity type that the ontology declares, with
  `POST /v1/ontologies/{id}/pending-types/{ptId}/map`: NAMS stores a new
  revision, with the type's label as an extraction alias of `target`, and
  returns it as an `OntologyVersion`. The revision is not active until
  `ontology.activate` binds it. Both methods are REST only: the bridge
  transport raises `NotSupportedError` before any request.
- **REST: `long_term.bulk_add_entities(entities)`** creates up to 100
  entities with `POST /v1/entities/bulk`, in order, each resolved against
  those before it. Each `NewEntity` takes `name`, `type`, `description`,
  `properties` and its own `user_id`. The `BulkEntitiesResult` counts the
  entities created, merged, queued for review and failed, and has one
  `BulkEntityOutcome` per entity sent, by `index`: its `id` and `resolution`
  (with `merged_into` or `duplicate_of`), or the `error` that NAMS reports
  for an entity it did not write. NAMS writes the others and answers 200, so
  a failed entity raises nothing. A longer or empty list raises NAMS's 400,
  `BadRequestError`.
- **REST: `long_term.bulk_add_relationships(relationships)`** creates up to
  100 relationships with `POST /v1/relationships/bulk`. Each
  `NewRelationship` takes `source_id`, `target_id`, `relationship_type`,
  `confidence`, `properties` and its own `user_id`. The
  `BulkRelationshipsResult` counts the relationships created, reasserted and
  failed, and has one `BulkRelationshipOutcome` per relationship sent, with
  its `id` or its `error`. A confidence that `add_relationship` refuses
  raises `ValidationError` for the whole call, before any request.
- **REST: `long_term.expand_graph(node_id, *, loaded_ids, depth, user_id)`**
  reads the neighbourhood of a node of any memory label with
  `POST /v1/graph/expand`: the new neighbours, as `ExpandedNode` (`id`,
  `labels`, and its `properties` as NAMS stores them), the relationships
  among them, the node and `loaded_ids`, as `ExpandedEdge`, and `truncated`,
  `total` and `shown`, since NAMS returns 200 new neighbours at most. `depth`
  is 1 to 3, NAMS's default 1; another raises `ValidationError` before any
  request.
- **`long_term.add_entity` takes `properties`**, the entity's typed property
  values, sent to NAMS with their keys as written. A value that is not a
  string raises `ValidationError`, before any request, in `add_entity` and
  `bulk_add_entities`. On the bridge transport `properties` raises
  `NotSupportedError`, before any request.
- The bulk methods and `expand_graph` are REST only: the bridge transport
  raises `NotSupportedError` before any request. A blank `user_id`, on any
  item of a bulk call, raises `ValidationError`.
- **REST: `long_term.get_related_entities(entity_id, ...)`** walks the
  relationships between entities from one entity, in both directions, with
  `GET /v1/entities/{id}/related`. It takes `relationship_type`, `depth` (1 to
  3; another raises `ValidationError` before any request), `limit` and
  `user_id`, and returns the entities nearest first, each with its `hops`,
  and `truncated` when NAMS reached more. An unknown entity, or one outside
  the user's memory, raises NAMS's 404 as a `TransportError`.
- **REST: `ontology.get_version(ontology_id, revision)`** reads one revision
  of an ontology, with its document, from
  `GET /v1/ontologies/{id}/versions/{revision}`. REST only.
- **`DatabaseSwitch.retry` and `message`.** A switch to a managed database
  that is still starting answers 202 with `retry` and `status`
  `provisioning`: the workspace is already managed, and
  `workspace.provision` continues the work.
- **`ResolutionConfig.coref_merge` and `vector_overfetch`**, read from NAMS
  and sent by `workspace.set_resolution_config`.
- **`workspace.reprovision(restore_from_archive=...)`** restores a snapshot,
  as `provision` does.
- **`reasoning.search_steps(query, *, limit=None, success_only=None,
  min_score=None, user_id=None)`** sends `POST /v1/reasoning/steps/search`
  and returns the steps like the query as `StepMatch` values: each step as a
  trace returns it, with its `score` and its trace's `task`, `outcome` and
  `success` beside it. NAMS ranks the steps by similarity when its embedding
  service answers, and otherwise matches the text of their thought, action
  and observation. `limit` is 1 to 50 (NAMS's default is 10), and `user_id`
  keeps only the steps of that user's conversations; an argument left None
  is not sent, and a blank `user_id` raises `ValidationError`. REST only: the
  bridge transport raises `NotSupportedError` before any request.
- **`reasoning.link_trace_to_message(trace_id, message_id)`** sends
  `PUT /v1/reasoning/traces/{traceId}/message`: it records the message that
  started a trace that was started before the message was known. REST only.
- **Traces, steps and tool calls take the fields that only NAMS takes.**
  `start_trace` takes `metadata` and `triggered_by_message_id`; `record_step`
  takes `trace_id`, which records the step as the trace's next step, and
  `metadata`; `record_tool_call` takes `message_id` and `touched_entity_ids`;
  `complete_trace` takes `error_kind`, `metrics` and `related_entity_ids`;
  `get_similar_traces` takes `min_score` and `session_id`. Metadata holds
  strings and metrics finite numbers: any other value, a bool included,
  raises `ValidationError` before any request. The TCK bridge protocol has no
  field for any of them, so the bridge transport raises `NotSupportedError`,
  before any request, when one is given.
- **`AgentStep` gains `trace_id` and `step_number`** on REST, from
  `record_step`, `list_steps` and `get_trace_by_conversation`, for a step
  recorded under a trace.
- **`reasoning.list_traces` works on REST.** It sends
  `GET /v1/reasoning/traces` with the session id as `conversationId`, and
  reads each trace with its steps and their tool calls, as
  `get_trace_with_steps` does; it raised `NotSupportedError` before. NAMS
  sends no tool output in the list, so a listed tool call's `output` is None.
  The bridge still sends `list_traces`.
- **`user_id` on every method whose NAMS operation takes it**, keyword-only:
  `short_term.list_conversations` and `search_messages`,
  `long_term.add_entity`, `search_entities`, `get_entity_by_name`,
  `list_entities`, `get_entity`, `get_entity_history`, `get_entity_graph` and
  `add_relationship`, and `reasoning.get_similar_traces` and `list_traces`. A
  read with a user returns only that user's memory, so shared entities are
  left out; a read without one returns every user's memory and the shared one.
  `Entity.user_id` is the user whose memory holds the entity, and `None` on a
  shared one. `search_messages` with a session and a user sends
  `POST /v1/messages/search` with both, since the session's route takes no
  user. An `add_entity` with a user that NAMS merges reads the merged entity
  in that user's memory. A blank `user_id`, empty or whitespace only, raises
  `ValidationError` before any request, on both transports. REST only.
- **`long_term.get_entity_by_name` takes `type`**, which keeps the matches of
  that type.
- **`client.delete_user_memory(user_id)`** deletes one user's memory: the
  conversations created with `user_id`, with everything they own, and the
  entities in that user's memory. It sends `DELETE /v1/memory` again while
  NAMS answers `incomplete`, and returns a `UserMemoryDeletion`, whose
  `deleted` adds up what every call deleted. Each call can take up to about a
  minute, so its request times out after 60 seconds, or after the client's
  `timeout` when that is longer. REST only: it raises `NotSupportedError` on
  the bridge.
- **`short_term.get_extraction_status(conversation_id)`** reads where entity
  extraction stands for each of the conversation's messages, oldest first:
  an `ExtractionStatus` with `messages`, each a `MessageExtractionStatus`
  (`id`, `role`, `status`, `last_run_at`, `attempts`, `error`), and
  `summary`, the number of messages in each status. `status` is an
  `ExtractionState`: `pending`, `processing`, `done`, `error` or `skipped`.
  It sends `GET /v1/conversations/{id}/extraction-status`. The bridge
  transport raises `NotSupportedError` before any request, since the bridge
  protocol has no such method.
- **`short_term.delete_conversation(conversation_id, purge="extracted")`**
  also removes what was extracted only from the conversation: its entities
  and their aliases, and the relationships between them. It sends
  `purge=extracted`, and the result's `purged` holds the `PurgeCounts`
  (`entities`, `relationships`, `aliases`) that NAMS removed. The method now
  returns a `DeleteConversationResult`, whose `purged` is None without a
  purge, when the entities stay. Only the delete that removes the
  conversation can purge. On the bridge transport, whose
  `delete_conversation` takes no purge, a purge raises `NotSupportedError`
  before any request.
- **`reasoning.get_trace_with_steps` works on REST.** It sends
  `GET /v1/reasoning/traces/{traceId}` and reads the trace with its steps in
  step order, each with its tool calls in time order; it raised
  `NotSupportedError` before. A trace NAMS does not find (404) is None, as on
  the bridge, which still sends `get_trace_with_steps`. A step's `reasoning`,
  `actionTaken` and `result` are its `thought`, `action` and `observation`,
  and its conversation is its `session_id`.
- **A trace and its steps carry every field NAMS returns.** `ReasoningTrace`
  gains `user_id`, `error_kind`, `metrics`, `metadata`, `score` and
  `updated_at`, and `ReasoningStep` gains `session_id`, `metadata` and
  `created_at`, on REST; the bridge transport leaves them None. `metrics` and
  `metadata` keep their keys as written.
- **`reasoning.add_step` works on REST.** It sends `POST /v1/reasoning/steps`
  with the trace id as `traceId` and the `thought`, `action` and
  `observation` as `reasoning`, `actionTaken` and `result`, and reads the step
  NAMS returns, numbered in its trace; it raised `NotSupportedError` before.
  NAMS requires a thought and an action, so on REST a step without either, or
  with either empty, raises `ValidationError` before any request. The bridge
  still sends `add_step` as it is.
- **REST: `reasoning.get_similar_traces(task, *, limit=5, success_only=True)`**
  sends `POST /v1/reasoning/traces/similar` with the task as `query`, and
  `limit` and `successOnly`, and reads the traces NAMS finds, each with its
  steps and their tool calls. It raised `NotSupportedError` on REST. NAMS
  takes a `limit` of 1 to 20 and refuses another with `InvalidLimitError`.
  The bridge still sends `get_similar_traces`.
- **`reasoning.complete_trace` works on REST.** It sends
  `POST /v1/reasoning/traces/{traceId}/complete` with the `outcome` and
  `success` that it is given, and reads the completed trace NAMS returns; it
  raised `NotSupportedError` before. Without either it still marks the trace
  complete. The bridge still sends `complete_trace`.
- **`MemoryClient(..., workspace_id=...)` names the workspace that an
  account-wide (admin) API key acts on**, read from `MEMORY_WORKSPACE_ID` when
  it is `None`. The REST transport sends it as `X-Workspace-Id` on every
  request but those of `client.auth`, which act on the account; the bridge
  transport sends none. A workspace key needs none, and NAMS refuses another
  workspace with 403. An `X-Workspace-Id` entry in `headers` wins.
- **REST: `connect()` raises `BadRequestError` when NAMS answers 400**, as it
  does for an admin key without a workspace (`workspace_id required`). It
  returned before, and the next call failed.
- **REST: `client.ontology`**, the ontologies that extraction validates
  against: `list`, `get`, `get_active`, `clone_template`, `create`,
  `update`, `activate`, `delete`, `import_document`, `diff`, `migrate` and
  `get_migration`, with the types `OntologySummary`,
  `Ontology`, `OntologyRecord`, `OntologyVersion`, `OntologyDocument`,
  `DomainInfo`, `EntityTypeDef`, `PropertyDef`, `RelationshipDef`,
  `ActiveOntology`, `OntologyImportResult`, `ImportWarning`, `OntologyDiff`,
  `EntityTypeDiff`, `EntityTypeChange`, `TypeRename`, `RelationshipDiff`,
  `ModeChange`, `TypeMapping`, `MigrationSpec` and `MigrationJob`. A field
  that NAMS names `from` is `from_`. On the bridge transport each method
  raises `NotSupportedError` before any request: the TCK bridge protocol has
  no ontology methods.
- **`reasoning.start_trace` works on REST.** It sends
  `POST /v1/reasoning/traces` with the session id as `conversationId` and the
  task, and reads the trace NAMS returns; it raised `NotSupportedError`
  before. The bridge still sends `start_trace`.
- **REST: `long_term.add_relationship` sends `POST /v1/relationships`.** It
  raised `NotSupportedError` on REST. `Relationship` has `predicate`,
  `confidence` and `created`, as NAMS returns them: `predicate` is the type as
  written when NAMS stored the relationship under its fallback type, and
  `created` is `False` when NAMS re-asserted one that already existed. The
  bridge transport leaves the three `None`.
- **REST: `long_term.merge_duplicate_entities`** sends `POST
  /v1/entities/{id}/merge` and returns the entity that remains, which NAMS may
  have resolved from the target. With `canonical_name` it then names that
  entity with `PUT /v1/entities/{id}`. It is two requests, not one
  transaction: when the PUT fails, the merge has happened, and the call raises
  the PUT's error. It needs NAMS 2.4.1, which returns the entity from both
  requests. It raised `NotSupportedError` on REST.
- **REST: reads that NAMS cuts off say so.** `Conversation.truncated` (from
  `get_conversation`) and `EntityGraph.truncated` are true when NAMS returned
  as many items as the limit, so there may be more; they are None on the
  bridge transport. NAMS returns only the newest 200 messages of a
  conversation. `get_entity_graph` takes a `limit` (1 to 1000; NAMS's default
  is 250).
- **`query.cypher` pages its rows.** It takes an `offset`, and its result
  carries `offset`, `has_more` and `next_offset`: NAMS returns at most 1000
  rows per call, and none past row 10,000.

- **An error type per REST failure.** A REST call raises `BadRequestError`
  (400), `InvalidLimitError` (400 `invalid_limit`, a `BadRequestError` with
  `max`), `ConflictError` (409), `UnprocessableEntityError` (422),
  `ExternalDatabaseError` (424), `RateLimitError` (429) or
  `ServiceUnavailableError` (503), each a `TransportError`, and
  `ForbiddenError` (403), an `AuthenticationError`.
- **`TransportError.code` and `retry_after`.** `code` is the NAMS error code,
  read from a body's `code` field or else its `error` field. `retry_after` is
  a `Retry-After` header given in seconds.
- **`AuthenticationError.status_code` and `body`.**
- **REST retries a request NAMS refused before acting.** A 409
  `database_busy`, a 429 `rate_limited`, or a 503 `writes_paused` or
  `user_partition_not_ready`, with `Retry-After` is sent again after that wait,
  POST included. A wait longer than `max_retry_wait` (default 120 seconds)
  fails at once with `retry_after` set. A 429 with another code, a 5xx, or a
  refusal without `Retry-After` is not retried, whatever the method.
- **REST retries a GET, PUT or DELETE that timed out or lost its
  connection**, after 0.5s and then 1s. A POST is not, because NAMS may have
  acted on it.
- **The `max_retries` and `max_retry_wait` client options.** `max_retries`
  (default 2) bounds the retries above, and 0 turns them off. Cancelling the
  task stops a request and the wait before a retry.
- **`Entity.resolution` reports a merge by `add_entity`.** When NAMS merges
  the name onto an existing entity, `add_entity` returns that entity, read with
  `get_entity`, with `resolution` (an `EntityResolution`: `outcome` `"merged"`,
  `merged_into`, `confidence`) set; when that entity is gone, the name and type
  sent under its id. It returned an entity with only an id before.
  `resolution` is `None` after any other answer, and on the bridge transport.
- **REST: `long_term.get_entity_by_name` works.** It sends
  `GET /v1/entities/by-name` and returns the best of NAMS's matches, or None
  when none matches. It raised `NotSupportedError` on REST before. NAMS
  matches as its resolver does: case, punctuation and corporate suffixes are
  ignored, aliases count, and one name can match entities of several types.
- **`auth.rotate_api_key(key_id)`** mints a key with the label and scopes of
  the key `key_id`, revokes that key, and returns the new key with its
  plaintext.

- **Where an observation or a reflection comes from, and a relationship's
  direction, on REST.** `Observation.source_msg_ids` names the messages an
  observation was made from, `Reflection.source_obs_ids` the observations a
  reflection was made from, and `Reflection.superseded_by_id` the reflection
  that replaced it. `EntityRelationshipRef.direction` is `"out"` or `"in"`.
  The hosted service sends no window, so `Observation.window_start` and
  `window_end` stay `None` on REST.
- **REST: `reasoning.get_tool_stats(tool_name=None)`** reads each tool's
  counters from `GET /v1/reasoning/tools/stats`, most-called first, with the
  tool name sent as `toolName`. It raised `NotSupportedError` on REST. The
  bridge still sends `get_tool_stats`.
- **`ToolStats.last_used_at`** is when the tool was last called. NAMS sends
  it; it is `None` on the bridge transport.
- **`client.skills`**, a namespace for the skills that NAMS distills from a
  workspace's memory: `get_capabilities`, `generate`, `get_run`, `list`,
  `get`, `review`, `publish`, `delete`, `list_published`, `download`,
  `verify`, `explain_provenance`, `get_drift` and `get_governance`, with the
  `SkillScope` that `generate` takes; `download` returns the zip's `bytes`.
  They are REST only: the bridge transport raises `NotSupportedError` before
  any request.
- **`skills.preview_edit`, `skills.commit_edit` and
  `skills.extract_subprocedure`**: check an edit of a skill's procedure without
  changing it (`SkillEditPreview`), queue a run that applies it as a new
  version for review, and queue a run that lifts steps into a sub-procedure
  skill. An edit is a list of `SkillEditOp`. REST only.
- **`client.workspace`**, a namespace for workspace administration:
  `create`, `list`, `get`, `rename`, `delete`, `provision`, `reprovision`,
  `list_archives`, `list_members`, `invite_member`, `remove_member`,
  `list_invitations`, `revoke_invitation`, `list_my_invitations`,
  `accept_invitation`, `decline_invitation`, `leave`, `get_database`,
  `switch_database`, `test_database_connection`,
  `reveal_database_credentials`, `get_resolution_config`,
  `set_resolution_config`, `get_relations_config` and
  `set_relations_config`, with their dataclasses (`Workspace`,
  `ProvisionResult`, `WorkspaceMember`, `WorkspaceInvitation`,
  `MemberInvite`, `DatabaseConfig`, `DatabaseConnectionInput`,
  `ResolutionConfig`, `RelationsConfig` and others). Most need a user token,
  which the client sends as it sends an API key, from `api_key` or
  `token_provider`; NAMS refuses an API key with `ForbiddenError`. `create`,
  `list`, `list_my_invitations`, `accept_invitation`, `decline_invitation`
  and `leave` act on the caller and send no `X-Workspace-Id`. On REST,
  `invite_member` without exactly one of `email` and `user_id`, and a switch
  to an external database without its connection, raise `ValidationError`
  before any request. They are REST only: the bridge transport raises
  `NotSupportedError` before any request.

### Changed

- **REST: `long_term.update_entity` returns the entity of NAMS's answer** to
  `PUT /v1/entities/{id}`, and no longer reads it with a GET afterwards. It
  needs NAMS 2.4.1.
- **REST: `clear_all_data()` deletes all memory of the workspace.** It sends
  `DELETE /v1/memory/all`, again while NAMS answers `incomplete`, until NAMS
  answers `deleted`, and raises the REST error when NAMS refuses. Each round
  can take up to about a minute, so its request times out after 60 seconds,
  or after the client's `timeout` when that is longer. It sent
  nothing on REST before. The ontology, settings, members and API keys stay.
  On the bridge it still sends `clear_all_data` and ignores a failure.
- **A REST failure's message gives the service's code and text.** It reads
  `<method> failed: HTTP <status>: <code>: <text>`, leaving out the code and
  text when the body has neither, a 401 or 403 included. `connect()` and the
  bridge transport keep their messages.

- **The package's PyPI metadata is complete.** It declares its licence as
  the SPDX expression `Apache-2.0` and ships the licence text, lists its
  classifiers and keywords, and links the issue tracker and this changelog.

### Fixed

- **REST: `search_messages(threshold=...)` works against NAMS.** NAMS takes no
  threshold and answers a search that sends one with 400 `unknown field:
  threshold`. The REST transport no longer sends it, and drops each result
  scored below the threshold instead; a result without a score, such as a text
  match, is kept. The bridge transport still sends the threshold.
- **REST: `search_messages` without a `session_id` searches every
  conversation.** It raised a missing path param error before any request; it
  now sends `POST /v1/messages/search` with the query and limit, and keeps the
  results at or above the threshold, as a search of one conversation does.
- **REST: `record_tool_call` works.** It sent `arguments` and `result`, which
  NAMS does not read, and no `input`, so NAMS refused every call with a 400.
  It now sends the arguments as their JSON text in `input`, and `result` in
  `output`: a string as it is, and any other value as its JSON text. The
  bridge transport sends what it sent before.
- **REST: `auth.refresh_access_token` works.** It sent the refresh token as
  `refreshToken`, which NAMS refuses with a 400, and read the access token
  from `access_token`, where NAMS sends `token`. A refresh token that NAMS
  refuses, such as one from an MCP OAuth grant, raises
  `AuthenticationError`.
- **The LangGraph `MemoryCheckpointSaver` writes checkpoints on REST.** It
  sent `checkpoint: True` in the message metadata, so NAMS refused every
  `aput` with 400. It now sends `checkpoint: "true"`, and each LangGraph
  metadata value that is not a string as its JSON text (`step: 3` as `"3"`).
- **REST `add_entity` sends only the fields that NAMS declares.** It sent the
  type a second time, as `entityType`.
- **REST: response fields are read under the names that NAMS sends.**
  `get_entity` relationships had an empty `type`, now read from
  `relationshipType`, and `get_entity_history` mentions an empty `timestamp`,
  now read from `createdAt`.
