# neo4j.nams (development version)

## Breaking changes

* `long_term$add_relationship()` takes a `confidence`, after `properties`
  and before `user_id`, so a call that passed `user_id` by position names it
  now. NAMS stores the confidence and returns it, above 0 and at most 1, and
  takes 1 when it is `NULL`. One of 0 or below or above 1 or anything but a
  single number, which NAMS refuses with its 400, and `NaN`, `NA` or an
  infinity, which JSON cannot carry, stop with a `nams_validation_error`
  before any request. The
  bridge transport stops a confidence with a `nams_rest_only_error` before
  any request: the TCK bridge protocol's `add_relationship` has no field for
  it.
* `long_term$add_entity()` takes `properties` after `description`, so a call
  that passed `user_id` by position names it now.
* `long_term$get_related_entities()` returns `list(entities, truncated)`,
  not a list of entities, and each entity has its `hops`. On the bridge
  transport `truncated` and `hops` are `NULL`, and a `limit` stops with a
  `nams_rest_only_error` before any request.
* The Skills methods return each field that the pinned spec now declares for
  their response, under its snake_case name (`run_id`, `skill_version_id`,
  `grounding_score`), in the order that NAMS sent it, where they returned
  NAMS's camelCase names. `skills$list()` returns the list of skill
  summaries, not `list(skills = ...)`, and `list_published()` names the
  manifest's `$schema` `schema`.
* A version no longer reads `semver_tag`, and a database connection no
  longer reads `expires_at`, nor the connections `ro`: NAMS never sent them,
  and its spec no longer declares them.

* A user on the bridge transport stops with a `nams_rest_only_error`, before
  any request, on every method but `short_term$create_conversation()`: the
  TCK bridge protocol gives no other method a user.
* The paging and filter arguments that only NAMS takes stop on the bridge
  transport with a `nams_rest_only_error`, before any request, where the
  bridge sent them: `cursor` in `short_term$list_conversations()`, `type` in
  `long_term$search_entities()` and `long_term$get_entity_by_name()`, `limit`
  in `long_term$get_entity_graph()`, `offset` in `reasoning$list_traces()`
  and `offset` in `query$cypher()`. The TCK bridge protocol has no field for
  them. The REST transport sends them as before.
* `mcp_tools()`, `mcp_dispatch()` and `register_memory_tools()` are removed.
  They gave an application's own LLM a copy of 12 memory tools, with inputs
  that differ from the hosted tools. Connect agents to the hosted NAMS MCP
  server at `https://memory.neo4jlabs.com/mcp` instead.
* User data keeps its keys in both directions on the REST transport. It maps
  the fields of each operation by the names in the pinned spec, and no longer
  converts every key between snake_case and camelCase. Conversation and
  message metadata and Cypher `params` are sent as written, so a metadata key
  `source_app` is stored as `source_app` and a query that uses `$user_id` gets
  its parameter. Metadata and Cypher `rows` come back as stored, so a key
  `traceId` reads back as `traceId`, not `trace_id`. Metadata that an earlier
  version stored with a multi-word key was stored in camelCase (`sourceApp`),
  and now reads back that way. Cypher `stats` come back as NAMS sends them.
* `snake_to_camel()` and `camel_to_snake()` are removed. The REST transport
  no longer uses them.
* On the REST transport, `auth$refresh_access_token()` returns the access
  token as `access_token`, where it returned `token`. NAMS sends no lifetime,
  so `expires_in` is `NULL` on REST.
* Conversation and message metadata holds strings only, as NAMS stores it;
  NAMS answered 400 to any other value. A metadata value of `add_message()`,
  `create_conversation()` or `bulk_add_messages()` that is not a single
  string stops with a `nams_validation_error` before any request, on both
  transports. A value that is not a string read back, which only the TCK
  reference bridge sends, is its JSON text (`0.87` as `"0.87"`).
* API keys follow the NAMS key model. `auth$create_api_key(label, category,
  workspace_id = NULL, allow_provision = NULL)` takes a required `category`,
  `"workspace"` or `"admin"`, and no `scopes`: NAMS sets a key's scopes from
  its category. A workspace key needs `workspace_id`; NAMS refuses
  `workspace_id` and `allow_provision` for an admin key. `list_api_keys()` and
  `reveal_api_key(key_id)` no longer take a workspace ID, which NAMS has no
  parameter for: the list holds the caller's keys of every workspace. On
  REST, `scopes` is read from the comma-separated string that NAMS sends, and
  a key has `category` and `revoked_at` when NAMS sends them. The key methods
  stop with a `nams_rest_only_error` on the bridge transport, before any
  request: the TCK bridge protocol has no API-key methods.
* `auth$refresh_access_token()` stops with a `nams_rest_only_error` on the
  bridge transport, before any request. The TCK bridge protocol has no
  refresh method, and a bridge answered the `refresh_access_token` that it
  sent with a 404. The REST transport is unchanged.

* On the REST transport, `long_term$get_entity_graph()` edges name their
  endpoints `source` and `target` (were `source_id` and `target_id`),
  `long_term$get_entity_history()` mentions name their time `timestamp` (was
  `created_at`), and `long_term$get_entity()` relationships name their type
  `type` (was `relationship_type`). These are the names that the other SDKs
  use, and that the bridge transport returns for the graph and the history.
* `short_term$list_conversations()` returns one page, a list with
  `conversations` and `next_cursor`. Pass `next_cursor` as the new `cursor`
  argument to read the next page; it is `NULL` on the last one.
* `long_term$list_entities()` returns one page, a list with `entities` and
  `next_cursor`. NAMS returns at most `limit` entities (50 by default, 200 at
  most); pass `next_cursor` as the new `cursor` argument to read the next
  page. NAMS sets it whenever the page is full, so the page after a full last
  one is empty; it is `NULL` when there are no more, and on the bridge
  transport. `parse_entity_list()` is now `parse_entity_page()`.
* `reasoning$list_traces()` returns one page, a list with `traces` and
  `has_more`, and takes a new `offset` argument. Its `limit` defaults to
  `NULL`, which sends no limit, where it sent 100: on REST the page holds
  NAMS's default of 20, and NAMS refuses a `limit` outside 1 to 100 with a
  400. NAMS pages by offset, with no cursor: read the next page from `offset`
  plus the traces read while `has_more` is `TRUE`. On the bridge `has_more`
  is `NULL`.
* The package needs R 4.1.0 or later and httr2 1.1.0 or later. httr2 1.1.0
  brings curl 6.1.0, in which an interrupt no longer turns into an error.
  With an older curl, an interrupt during a GET, PUT or DELETE was taken for
  a lost connection, and the request was sent again.

## New features

* On the REST transport, `long_term$count_entities(user_id = NULL)` returns
  the number of entities in the workspace, or in one user's memory, as an
  integer, from `GET /v1/entities/count`; an entity merged into another is
  not counted. The bridge transport stops it with a `nams_rest_only_error`
  before any request.
* On the REST transport, `long_term$list_entities()` takes `sort` (`"name"`,
  `"type"`, `"confidence"`, or NAMS's default `"updatedAt"`), `order`
  (`"asc"`, or NAMS's default `"desc"`), `cursor`, `from` and `to`. NAMS
  lists only the entities that have a value for the sort field. `from` and
  `to` are `POSIXct` times, sent as RFC 3339 in UTC, and keep the entities
  created at or after, and at or before, them; any other value stops with a
  `nams_validation_error` before any request. The bridge transport stops
  each with a `nams_rest_only_error` before any request.
* On the REST transport, `long_term$get_entity_graph()` takes `type`, `from`
  and `to`, read as `list_entities()` reads them; `type = "__other__"` keeps
  the entities whose type the active ontology does not declare. Its
  `truncated` is the one that NAMS sends, where the SDK computed it from the
  limit. The bridge transport stops each with a `nams_rest_only_error`
  before any request.
* `mem$reviews`, the entity-resolution review queue, on REST only.
  `reviews$list(status, band, limit, offset)` returns one page of
  `GET /v1/reviews`: `pairs`, and `truncated` when NAMS returned as many as
  the limit (50 when none is given). `reviews$get_stats()` returns the
  queue's counts, top type conflicts and confidence distribution.
  `reviews$decide(source_id, target_id, action, merge_into, resolved_type,
  skip_reason)` confirms, rejects, redirects (`"merge_into"`) or skips one
  pair; `reviews$reopen(source_id, target_id)` puts it back in the queue,
  reversing a merge. Both compute the pair's pairId as NAMS does, with the
  new `openssl` import. The bridge transport stops each with a
  `nams_rest_only_error` before any request.
* REST: `ontology$list_pending_types(ontology_id = NULL)` lists the types
  that extraction met and the ontology did not declare, the most often seen
  first, each with `id`, `label`, `status`, `count`, `version_id`,
  `first_seen_entity_id` and `first_seen_at`. Without `ontology_id` it reads
  `GET /v1/ontologies/pending-types`, the types met under the workspace's
  active version; with it, `GET /v1/ontologies/{id}/pending-types`, those
  met under any version of that ontology, and a blank one stops with a
  `nams_validation_error` before any request. `status` is the string that
  NAMS sends: pending, review, rejected or mapped, and a status that NAMS
  adds reads as it is.
* REST: `ontology$map_pending_type(ontology_id, pending_type_id, target)`
  maps a pending type to an entity type that the ontology declares, with
  `POST /v1/ontologies/{id}/pending-types/{ptId}/map`: NAMS stores a new
  revision, with the type's label as an extraction alias of `target`, and
  returns it as a version. The revision is not active until
  `ontology$activate()` binds it. Both methods are REST only: the bridge
  transport stops with a `nams_rest_only_error` before any request.
* REST: `long_term$bulk_add_entities(entities)` creates up to 100 entities
  with `POST /v1/entities/bulk`, in order, each resolved against those
  before it. Each entity is a `bulk_entity(name, type, description,
  properties, user_id)`. The result has one item per entity sent, in
  `results`, by `index`: its `id` and `resolution` (with `merged_into` or
  `duplicate_of`), or the `error` that NAMS reports for an entity it did not
  write, with the counts `created`, `merged`, `review_pending` and `failed`.
  NAMS writes the others and answers 200, so a failed entity stops nothing.
  A longer or empty list stops with NAMS's 400, a `nams_bad_request_error`.
* REST: `long_term$bulk_add_relationships(relationships)` creates up to 100
  relationships with `POST /v1/relationships/bulk`. Each is a
  `bulk_relationship(source_id, target_id, relationship_type, confidence,
  properties, user_id)`. The result has one item per relationship sent, with
  its `id` or its `error`, and `created` `FALSE` for one that NAMS did not
  create, with the counts `created`, `reasserted` and `failed`. A
  `confidence` that `add_relationship()` refuses stops the whole call with a
  `nams_validation_error`, before any request.
* REST: `long_term$expand_graph(node_id, loaded_ids, depth, user_id)` reads
  the neighbourhood of a node of any memory label with
  `POST /v1/graph/expand`: the new neighbours in `nodes` (`id`, `labels`, and
  its `properties` as NAMS stores them), the relationships among them, the
  node and `loaded_ids` in `edges` (`source_id`, `target_id`, `type` and the
  rest), and `truncated`, `total` and `shown`, since NAMS returns 200 new
  neighbours at most. `depth` is 1 to 3, NAMS's default 1; another stops
  with a `nams_validation_error` before any request.
* `long_term$add_entity()` takes `properties`, the entity's typed property
  values, sent with their keys as written. A value that is not a string
  stops with a `nams_validation_error`, before any request, in `add_entity()`
  and `bulk_add_entities()`. On the bridge transport `properties` stops with
  a `nams_rest_only_error`, before any request.
* The bulk methods and `expand_graph()` are REST only: the bridge transport
  stops with a `nams_rest_only_error` before any request. A blank `user_id`,
  on any item of a bulk call, stops with a `nams_validation_error`.
* REST: `long_term$get_related_entities(entity_id, ...)` walks the
  relationships between entities from one entity, in both directions, with
  `GET /v1/entities/{id}/related`. It takes `relationship_type`, `depth` (1
  to 3; another stops with a `nams_validation_error` before any request),
  `limit` and `user_id`, and returns the entities nearest first, each with
  its `hops`, and `truncated` when NAMS reached more. An unknown entity, or
  one outside the user's memory, stops with NAMS's 404 as a
  `nams_transport_error`.
* `ontology$get_version(ontology_id, revision)` reads one revision of an
  ontology, with its document, from
  `GET /v1/ontologies/{id}/versions/{revision}`. REST only.
* `workspace$switch_database()` returns `retry` and `message` when NAMS
  answers 202: the managed database is still starting, the workspace is
  already managed, and `workspace$provision()` continues the work.
* The resolution config reads and sends `coref_merge` and
  `vector_overfetch`.
* `workspace$reprovision(restore_from_archive = )` restores a snapshot, as
  `provision()` does.
* `reasoning$search_steps(query, limit = NULL, success_only = NULL,
  min_score = NULL, user_id = NULL)` sends `POST /v1/reasoning/steps/search`
  and returns the steps like the query, each as a list of `step`, as a trace
  returns it, and its `score` and its trace's `task`, `outcome` and `success`
  (`NULL` for a text match and for a step recorded without a trace). NAMS
  ranks the steps by similarity when its embedding service answers, and
  otherwise matches the text of their thought, action and observation.
  `limit` is 1 to 50 (NAMS's default is 10), and `user_id` keeps only the
  steps of that user's conversations; an argument left `NULL` is not sent,
  and a blank `user_id` stops with a `nams_validation_error`. REST only: the
  bridge transport stops with a `nams_rest_only_error` before any request.
* `reasoning$link_trace_to_message(trace_id, message_id)` sends
  `PUT /v1/reasoning/traces/{traceId}/message`: it records the message that
  started a trace that was started before the message was known, and returns
  `NULL` invisibly. REST only.
* Traces, steps and tool calls take the fields that only NAMS takes.
  `start_trace()` takes `metadata` and `triggered_by_message_id`;
  `record_step()` takes `trace_id`, which records the step as the trace's next
  step, and `metadata`; `record_tool_call()` takes `message_id` and
  `touched_entity_ids`; `complete_trace()` takes `error_kind`, `metrics` and
  `related_entity_ids`; `get_similar_traces()` takes `min_score` and
  `session_id`. Entity ids go as a JSON array, even when there is one.
  Metadata holds single strings and metrics single finite numbers: any other
  value stops with a `nams_validation_error` before any request. The TCK
  bridge protocol has no field for any of them, so the bridge transport stops
  with a `nams_rest_only_error`, before any request, when one is given.
* A step that `record_step()`, `list_steps()` or
  `get_trace_by_conversation()` reads gains `trace_id` and `step_number` on
  REST, for a step recorded under a trace.
* `reasoning$list_traces()` works on the REST transport. It sends
  `GET /v1/reasoning/traces` with the session id as `conversationId`, and
  reads each trace with its steps and their tool calls, as
  `reasoning$get_trace_with_steps()` does; it stopped with an error before.
  NAMS sends no tool output in the list, so a listed tool call's `output` is
  `NULL`. The bridge transport still sends `list_traces`.
* `user_id` on every method whose NAMS operation takes it:
  `short_term$list_conversations()` and `search_messages()`,
  `long_term$add_entity()`, `search_entities()`, `get_entity_by_name()`,
  `list_entities()`, `get_entity()`, `get_entity_history()`,
  `get_entity_graph()` and `add_relationship()`, and
  `reasoning$get_similar_traces()` and `list_traces()`. A read with a user
  returns only that user's memory, so shared entities are left out; a read
  without one returns every user's memory and the shared one. An entity's
  `user_id` is the user whose memory holds it, and `NULL` on a shared one.
  `search_messages()` with a session and a user sends
  `POST /v1/messages/search` with both, since the session's route takes no
  user. An `add_entity()` with a user that NAMS merges reads the merged entity
  in that user's memory. A blank `user_id`, empty or whitespace only, stops
  with a `nams_validation_error` before any request, on both transports. REST
  only.
* `long_term$get_entity_by_name()` takes `type`, which keeps the matches of
  that type.
* `client$delete_user_memory(user_id)` deletes one user's memory: the
  conversations created with that user, with everything they own, and the
  entities in that user's memory. It sends `DELETE /v1/memory` again while
  NAMS answers `incomplete`, and returns `user_id` and `deleted`, which adds
  up what every call deleted. Each call can take up to about a minute, so its
  request times out after 60 seconds, or after the client's `timeout` when
  that is longer. REST only: it stops with a `nams_rest_only_error` on the
  bridge.
* `short_term$get_extraction_status(conversation_id)` reads where entity
  extraction stands for each of the conversation's messages, oldest first:
  `list(messages, summary)`, where each message has `id`, `role`, `status`
  (`pending`, `processing`, `done`, `error` or `skipped`), `last_run_at`,
  `attempts` and `error`, and `summary` is the number of messages in each
  status. It sends `GET /v1/conversations/{id}/extraction-status`. On the
  bridge transport, whose protocol has no such method, it stops with a
  `nams_rest_only_error` before any request.
* `short_term$delete_conversation(conversation_id, purge = "extracted")`
  also removes what was extracted only from the conversation: its entities
  and their aliases, and the relationships between them. It sends
  `purge=extracted`, and returns, invisibly, `list(purged = list(entities,
  relationships, aliases))` with the counts NAMS removed; without `purge` it
  returns `list()` and the entities stay. Only the delete that removes the
  conversation can purge. On the bridge transport, whose
  `delete_conversation` takes no purge, a purge stops with a
  `nams_rest_only_error` before any request.
* `reasoning$get_trace_with_steps()` works on the REST transport. It sends
  `GET /v1/reasoning/traces/{traceId}` and reads the trace with its steps in
  step order, each with its tool calls in time order; it stopped with an
  error before. A trace NAMS does not find (404) is `NULL`, as on the bridge
  transport, which still sends `get_trace_with_steps`. A step's `reasoning`,
  `actionTaken` and `result` are its `thought`, `action` and `observation`,
  and its conversation is its `session_id`.
* A trace, its steps and their tool calls carry every field NAMS returns. A
  trace gains `user_id`, `error_kind`, `metrics`, `metadata`, `score` and
  `updated_at`; a step gains `session_id`, `metadata` and `created_at`; a
  tool call gains `input` and `output`, the text NAMS stores as it is, and
  `created_at`, which `explain_step()` and `get_trace_by_conversation()` now
  read too. They are `NULL` on the bridge transport, and a tool call's
  `arguments` and `result` are empty on REST. `metrics` and `metadata` keep
  their keys as written.
* `reasoning$add_step()` works on the REST transport. It sends
  `POST /v1/reasoning/steps` with the trace id as `traceId` and the `thought`,
  `action` and `observation` as `reasoning`, `actionTaken` and `result`, and
  reads the step NAMS returns, numbered in its trace; it stopped with an error
  before. NAMS requires a thought and an action, so on REST a step without
  either, or with either empty, stops with a `nams_validation_error` before
  any request. The bridge transport still sends `add_step` as it is.
* `reasoning$get_similar_traces()` works on the REST transport. It sends
  `POST /v1/reasoning/traces/similar` with the task as `query`, and `limit`
  and `successOnly`, and reads the traces NAMS finds, each with its steps and
  their tool calls; it stopped with an error before. NAMS takes a `limit` of 1
  to 20 and refuses another with a `nams_invalid_limit_error`. The bridge
  transport still sends `get_similar_traces`.
* `reasoning$complete_trace()` works on the REST transport. It sends
  `POST /v1/reasoning/traces/{traceId}/complete` with the `outcome` and
  `success` that it is given, and reads the completed trace NAMS returns; it
  stopped with an error before. Without either it still marks the trace
  complete. The bridge transport still sends `complete_trace`.
* `MemoryClient$new(..., workspace_id = ...)` names the workspace that an
  account-wide (admin) API key acts on, read from `MEMORY_WORKSPACE_ID` when
  it is `NULL`. The REST transport sends it as `X-Workspace-Id` on every
  request but those of `auth`, which act on the account; the bridge transport
  sends none. A workspace key needs none, and NAMS refuses another workspace
  with 403. An `X-Workspace-Id` in `headers` wins.
* On the REST transport, `connect()` stops with a `nams_bad_request_error`
  when NAMS answers 400, as it does for an admin key without a workspace
  (`workspace_id required`). It returned before, and the next call failed.
* `MemoryClient$ontology`, an `OntologyClient`, manages the ontologies that
  extraction validates against on REST: `list()`, `get()`, `get_active()`,
  `clone_template()`, `create()`, `update()`, `activate()`, `delete()`,
  `import_document()`, `diff()`, `migrate()` and `get_migration()`. Each
  result names its fields as NAMS does; a version's `document` is read from
  NAMS's `schema_json`. On the bridge transport each method stops with a
  `nams_rest_only_error` before any request: the TCK bridge protocol has no
  ontology methods.
* `reasoning$start_trace()` works on the REST transport. It sends
  `POST /v1/reasoning/traces` with the session id as `conversationId` and the
  task, and reads the trace NAMS returns; it stopped with an error before. The
  bridge transport still sends `start_trace`.
* `long_term$add_relationship()` sends `POST /v1/relationships` on the REST
  transport, where it stopped with an error. Its result has `predicate`,
  `confidence` and `created`, as NAMS returns them: `predicate` is the type as
  written when NAMS stored the relationship under its fallback type, and
  `created` is `FALSE` when NAMS re-asserted one that already existed. The
  bridge transport leaves the three `NULL`.
* REST: `long_term$merge_duplicate_entities()` sends `POST
  /v1/entities/{id}/merge` and returns the entity that remains, which NAMS may
  have resolved from the target. With `canonical_name` it then names that
  entity with `PUT /v1/entities/{id}`. It is two requests, not one
  transaction: when the PUT fails, the merge has happened, and the call stops
  with the PUT's error. It needs NAMS 2.4.1, which returns the entity from
  both requests. It stopped with an error on REST.
* REST: reads that NAMS cuts off say so. A conversation from
  `get_conversation()` and the graph from `get_entity_graph()` carry
  `truncated`, `TRUE` when NAMS returned as many items as the limit, so there
  may be more; it is `NULL` on the bridge transport. NAMS returns only the
  newest 200 messages of a conversation. `get_entity_graph()` takes a `limit`
  (1 to 1000; NAMS's default is 250).
* `query$cypher()` pages its rows. It takes an `offset`, and its result
  carries `offset`, `has_more` and `next_offset`: NAMS returns at most 1000
  rows per call, and none past row 10,000.
* REST failures raise typed conditions, all of class `nams_error`. A 401 is a
  `nams_authentication_error` and a 403 a `nams_forbidden_error`, which is
  also a `nams_authentication_error`. Any other failure is a
  `nams_transport_error`, and a 400, `invalid_limit`, 409, 422, 424, 429 or
  503 has a more specific class first, such as `nams_conflict_error`. Each
  carries `status` and `body`; a `nams_transport_error` also carries `code`,
  `retry_after` (seconds) and, for `invalid_limit`, `max`.
* The REST transport sends a request again when NAMS refused it before acting:
  a 409 `database_busy`, a 429 `rate_limited`, or a 503 `writes_paused` or
  `user_partition_not_ready`, with `Retry-After`, POST included. A wait longer
  than `max_retry_wait` (default 120 seconds) fails at once with `retry_after`
  set. A 429 with another code, a 5xx, or a refusal without `Retry-After` is
  not retried, whatever the method.
* The REST transport sends a GET, PUT or DELETE again after it times out or
  loses its connection, after 0.5s and then 1s. A POST is not, because NAMS
  may have acted on it.
* `MemoryClient$new()` and `RestTransport$new()` take `max_retries` (default
  2; 0 turns retry off) and `max_retry_wait`.
* `long_term$add_entity()` reports a merge. When NAMS merges the name onto an
  existing entity, it returns that entity, read with `get_entity()`, with a
  `resolution` element (`outcome` `"merged"`, `merged_into`, `confidence`);
  when that entity is gone, the name and type sent under its id. It returned
  an entity with only an id before. The entity has no `resolution` after any
  other answer, or on the bridge transport.
* `long_term$get_entity_by_name()` works on the REST transport. It sends
  `GET /v1/entities/by-name` and returns the best of NAMS's matches, or `NULL`
  when none matches; it stopped with an error on REST before. NAMS matches as
  its resolver does: case, punctuation and corporate suffixes are ignored,
  aliases count, and one name can match entities of several types.
* `auth$rotate_api_key(key_id)` mints a key with the label and scopes of the
  key `key_id`, revokes that key, and returns the new key with its plaintext.

* On the REST transport, observations have `source_msg_ids`, the messages
  they were made from, and reflections `source_obs_ids` and
  `superseded_by_id`, the observations they were made from and the reflection
  that replaced them. The hosted service sends no window, so an observation's
  `window_start` and `window_end` are `NULL` on REST.
* On the REST transport, `reasoning$get_tool_stats(tool_name = NULL)` reads
  each tool's counters from `GET /v1/reasoning/tools/stats`, most-called
  first, with the tool name sent as `toolName`. It stopped with an error on
  REST before. The bridge still sends `get_tool_stats`.
* Tool statistics have `last_used_at`, when the tool was last called. NAMS
  sends it; it is `NULL` on the bridge transport.
* `client$skills`, a namespace for the skills that NAMS distills from a
  workspace's memory: `get_capabilities()`, `generate()`, `get_run()`,
  `list()`, `get()`, `review()`, `publish()`, `delete()`, `list_published()`,
  `download()`, `verify()`, `explain_provenance()`, `get_drift()` and
  `get_governance()`, with `skill_scope()` to build the scope that
  `generate()` takes; `download()` returns the zip's bytes as a raw vector.
  They are REST only: the bridge transport stops with a `nams_rest_only_error`
  before any request.
* `skills$preview_edit()`, `skills$commit_edit()` and
  `skills$extract_subprocedure()`: check an edit of a skill's procedure
  without changing it, queue a run that applies it as a new version for
  review, and queue a run that lifts steps into a sub-procedure skill. An edit
  is a list of `skill_edit_op()`. REST only.
* `client$workspace`, a namespace for workspace administration: `create()`,
  `list()`, `get()`, `rename()`, `delete()`, `provision()`, `reprovision()`,
  `list_archives()`, `list_members()`, `invite_member()`, `remove_member()`,
  `list_invitations()`, `revoke_invitation()`, `list_my_invitations()`,
  `accept_invitation()`, `decline_invitation()`, `leave()`, `get_database()`,
  `switch_database()`, `test_database_connection()`,
  `reveal_database_credentials()`, `get_resolution_config()`,
  `set_resolution_config()`, `get_relations_config()` and
  `set_relations_config()`, with `database_connection()` to build an external
  Neo4j. Each returns a list with snake_case names. Most need a user token,
  which the client sends as it sends an API key, from `api_key` or
  `token_provider`; NAMS refuses an API key with a `nams_forbidden_error`.
  `create()`, `list()`, `list_my_invitations()`, `accept_invitation()`,
  `decline_invitation()` and `leave()` act on the caller and send no
  `X-Workspace-Id`. On REST, `invite_member()` without exactly one of `email`
  and `user_id`, and a switch to an external database without its
  connection, stop with a `nams_validation_error` before any request. They
  are REST only: the bridge transport stops with a `nams_rest_only_error`
  before any request.

## Minor improvements

* REST: `long_term$update_entity()` returns the entity of NAMS's answer to
  `PUT /v1/entities/{id}`, and no longer reads it with a GET afterwards. It
  needs NAMS 2.4.1.
* `clear_all_data()` deletes all memory of the workspace on the REST
  transport. It sends `DELETE /v1/memory/all`, again while NAMS answers
  `incomplete`, until NAMS answers `deleted`, and raises the REST condition
  when NAMS refuses. Each round can take up to about a minute, so its request
  times out after 60 seconds, or after the client's `timeout` when that is
  longer. It sent nothing on REST before. The ontology, settings,
  members and API keys stay. On the bridge it still sends `clear_all_data`
  and ignores a failure.
* A REST failure's message gives the method, the status and the service's
  code and text, `<method> failed: HTTP <status>: <code>: <text>`, in place of
  the raw response body; the code and text are left out when the body has
  neither. A 401 or 403 from a call reads the same way instead of
  `Authentication failed: <status>`; `connect()` and the bridge transport keep
  their messages.

* Every exported function and class has a help page, such as
  `?MemoryClient`, `?bulk_entity` and `?parse_helpers`.

## Bug fixes

* A bridge call whose arguments are all `NULL`, such as
  `reasoning$get_tool_stats()` without a tool name, sends the JSON object
  `{}`. It sent `[]`, which the TCK reference bridge answers with a 500.
* `short_term$search_messages()` with a `threshold` works against NAMS on the
  REST transport. NAMS takes no threshold and answers a search that sends one
  with 400 `unknown field: threshold`. The REST transport no longer sends it,
  and drops each result scored below the threshold instead; a result without
  a score, such as a text match, is kept. The bridge transport still sends the
  threshold.
* REST: `short_term$search_messages()` without a `session_id` searches every
  conversation. It stopped with a missing path param error before any
  request; it now sends `POST /v1/messages/search` with the query and limit,
  and keeps the results at or above the threshold, as a search of one
  conversation does.
* REST: `reasoning$record_tool_call()` works. It sent `arguments` and
  `result`, which NAMS does not read, and no `input`, so NAMS refused every
  call with a 400. It now sends the arguments as their JSON text in `input`,
  and `result` in `output`: a string as it is, and any other value as its JSON
  text. The bridge transport sends what it sent before.
* `auth$refresh_access_token()` works on the REST transport. It sent the
  refresh token as `refreshToken`, which NAMS refuses with a 400. A refresh
  token that NAMS refuses, such as one from an MCP OAuth grant, signals a
  `nams_authentication_error`.
* REST `long_term$add_entity()` sends only the fields that NAMS declares. It
  sent the type a second time, as `entityType`.
