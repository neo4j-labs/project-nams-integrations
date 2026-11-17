# Changelog

All notable changes to the `com.neo4jlabs:neo4j-nams` Maven artifact are
documented in this file. The format is based on
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/) and this project
follows [Semantic Versioning](https://semver.org).

## [Unreleased]

### Breaking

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
- **`shortTerm().listConversations` returns a `ConversationPage`**, with
  `conversations()` and `nextCursor()`. `ListConversations` takes the cursor
  as its third component; the one- and two-argument constructors stay.
- **`longTerm().listEntities` returns an `EntityList`**, with `entities()` and
  `truncated()`.
- **`ConversationHistory`, `EntityGraph` and `CypherResult` have more record
  components** (`truncated`; `offset`, `hasMore` and `nextOffset`). Their
  earlier constructors stay. `QueryConsole.cypher(String, Map)` is a default
  method that delegates to the new `cypher(String, Map, int)`, so a custom
  implementation of the interface implements that one instead.

### Added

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

### Changed

- **A REST failure's message gives the service's code and text.** It reads
  `<operation> failed: HTTP <status>: <code>: <text>`, leaving out the code
  and text when the body has neither. A bridge failure's keeps
  `<operation> failed with HTTP <status>`.
- **The await default is 300 seconds**, up from 30.
- **Releases are published to Maven Central from the shared `vX.Y.Z` tag**,
  which replaces `java-vX.Y.Z`.
