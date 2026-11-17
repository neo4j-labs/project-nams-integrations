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
  longer converts every key between snake_case and camelCase. Conversation
  and message metadata, Cypher parameters, and tool-call arguments and result
  are sent as written, and metadata and Cypher rows come back as stored.
  Cypher stats come back as NAMS sends them.
- **`short_term.list_conversations` returns one page**, a `ConversationPage`
  with `conversations` and `next_cursor`. Pass `next_cursor` as the new
  `cursor` argument to read the next page; it is None on the last one.
- **`long_term.list_entities` returns an `EntityList`**, with `entities` and
  `truncated`. NAMS returns at most `limit` entities (50 by default, 200 at
  most) and has no cursor for them; `truncated` is true when the list is full,
  so there may be more.

### Added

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

### Changed

- **A REST failure's message gives the service's code and text.** It reads
  `<method> failed: HTTP <status>: <code>: <text>`, leaving out the code and
  text when the body has neither, a 401 or 403 included. `connect()` and the
  bridge transport keep their messages.
