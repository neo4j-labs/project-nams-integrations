# Changelog

All notable changes to the `Neo4j.Nams` NuGet package are documented in this
file. The format is based on
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/) and this project
follows [Semantic Versioning](https://semver.org).

## [Unreleased]

### Breaking

- **`ShortTerm.ListConversationsAsync` returns one page**, a
  `ConversationPage` with `Conversations` and `NextCursor`. Pass `NextCursor`
  as the new `cursor` parameter to read the next page; it is null on the last
  one. `cursor` comes before `ct`, so a call that passes the token by position
  names it now: `ct: token`.
- **`LongTerm.ListEntitiesAsync` returns an `EntityList`**, with `Entities`
  and `Truncated`. NAMS returns at most `limit` entities (50 by default, 200 at
  most) and has no cursor for them; `Truncated` is true when the list is full,
  so there may be more.
- **`LongTerm.GetEntityGraphAsync` and `Query.CypherAsync` take a new
  parameter before `ct`** (`limit` and `offset`), so a call that passes the
  token by position names it now: `ct: token`.
- **The `Neo4j.Nams.Mcp` namespace is removed.** `McpHandler` and
  `McpToolDefinition` gave an application's own LLM a copy of 12 memory tools,
  with inputs that differ from the hosted tools. Connect agents to the hosted
  NAMS MCP server at `https://memory.neo4jlabs.com/mcp` instead.
- **REST: user data keeps its keys in both directions.** The REST transport
  maps the fields of each operation by the names in the pinned spec, and no
  longer converts every key between snake_case and camelCase. Conversation
  and message metadata, Cypher parameters, and tool-call arguments and result
  are sent as written, so a metadata key `source_app` is stored as
  `source_app` and a query that uses `$user_id` gets its parameter. Metadata
  and Cypher `Rows` come back as stored, so a key `traceId` reads back as
  `traceId`, not `trace_id`. Metadata that an earlier version stored with a
  multi-word key was stored in camelCase (`sourceApp`), and now reads back
  that way. Cypher `Stats` come back as NAMS sends them.

### Added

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

### Changed

- **A REST failure's message gives the service's code and text.** It reads
  `<method> failed: HTTP <status>: <code>: <text>`, where it ended at the
  status before; a text equal to the code is not repeated. A 401 or 403 from a
  call reads the same way instead of `Auth failed: <status>`, and a 404's
  `NotFoundException` instead of the raw response body. `ConnectAsync` and the
  bridge transport keep their messages.
- **The `RestTransport` and `AuthenticationException` constructors take more
  optional parameters.** Source that calls them compiles unchanged; a library
  built against an earlier version must be rebuilt.
