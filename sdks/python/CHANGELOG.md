# Changelog

All notable changes to the `neo4j-nams` PyPI package are documented in this
file. The format is based on
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/) and this project
follows [Semantic Versioning](https://semver.org).

## [Unreleased]

### Breaking

- **The package is now `neo4j-nams`, imported as `neo4j_nams`.** It was
  `neo4j-agent-memory-client`, imported as `neo4j_agent_memory_client`.
- **REST: user data keeps its keys in both directions.** The REST transport
  maps the fields of each operation by the names in the pinned spec, and no
  longer converts every key between snake_case and camelCase. Conversation and
  message metadata and Cypher parameters are sent as written, and metadata and
  Cypher rows come back as stored. Cypher stats come back as NAMS sends them.
- **`AccessTokenPair.expires_in` is `int | None`.** NAMS sends no lifetime
  with a refreshed token, so `refresh_access_token` returns `None` for it on
  REST, where it returned `0`. The bridge transport still fills it.
- **Conversation and message metadata holds strings only**, as NAMS stores
  it; NAMS answered 400 to any other value. The `metadata` of `add_message`,
  `create_conversation`, `BulkMessageInput`, `Message` and `Conversation` is
  `dict[str, str]`. A value that is not a string raises `ValidationError`,
  now exported from the package, before any request, on both transports, as
  does one in a message dict passed to `bulk_add_messages`. A value that is
  not a string read back, which only the TCK reference bridge sends, is its
  JSON text (`0.87` as `"0.87"`).

### Added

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

- **Where an observation or a reflection comes from, and a relationship's
  direction, on REST.** `Observation.source_msg_ids` names the messages an
  observation was made from, `Reflection.source_obs_ids` the observations a
  reflection was made from, and `Reflection.superseded_by_id` the reflection
  that replaced it. `EntityRelationshipRef.direction` is `"out"` or `"in"`.
  The hosted service sends no window, so `Observation.window_start` and
  `window_end` stay `None` on REST.

### Changed

- **A REST failure's message gives the service's code and text.** It reads
  `<method> failed: HTTP <status>: <code>: <text>`, leaving out the code and
  text when the body has neither, a 401 or 403 included. `connect()` and the
  bridge transport keep their messages.

### Fixed

- **REST: `search_messages(threshold=...)` works against NAMS.** NAMS takes no
  threshold and answers a search that sends one with 400 `unknown field:
  threshold`. The REST transport no longer sends it, and drops each result
  scored below the threshold instead; a result without a score, such as a text
  match, is kept. The bridge transport still sends the threshold.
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
- **REST: response fields are read under the names that NAMS sends.**
  `get_entity` relationships had an empty `type`, now read from
  `relationshipType`, and `get_entity_history` mentions an empty `timestamp`,
  now read from `createdAt`.
