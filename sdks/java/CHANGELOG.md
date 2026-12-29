# Changelog

All notable changes to the `com.neo4jlabs:neo4j-nams` Maven artifact are
documented in this file. The format is based on
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/) and this project
follows [Semantic Versioning](https://semver.org).

## [Unreleased]

## [1.0.1] - 2026-12-29

No change from 1.0.0. The six NAMS SDKs are released together, at one version.

## [1.0.0] - 2026-12-29

`com.neo4jlabs:neo4j-nams` is the new name of `org.neo4j:agent-memory-client`:
1.0.0 follows its 0.1.1, at one version with the other NAMS SDKs. The client
calls NAMS over REST; its new bridge transport runs the TCK conformance suite.

### Breaking

- **Depend on `com.neo4jlabs:neo4j-nams` and import `com.neo4jlabs.nams`**,
  in place of `org.neo4j:agent-memory-client` and `org.neo4j.agentmemory`.
  The `System.Logger` names follow.
- **The operations are grouped as in the other SDKs**, under `shortTerm()`,
  `longTerm()`, `reasoning()`, `query()` and `auth()`, with their names. The
  flat operations are removed; `deleteUserMemory` stays on the client.
- **The reasoning types are renamed**: `ReasoningStep` is `AgentStep`,
  `ReasoningTrace` `ConversationTrace`, `ReasoningStepExplanation`
  `AgentStepExplanation` and `NewReasoningStep` `NewAgentStep`.
- **The LangChain4j HTTP transport is removed.** Supply a JDK `HttpClient`
  with `jdkHttpClient(...)`, or a Spring client. A custom `HttpTransport`
  receives PUT.
- **A base URL without a version segment such as `/v1` selects the bridge
  transport**; `transportMode(TransportMode.REST)` keeps REST.
- **`listConversations` returns a `ConversationPage`**, with `nextCursor()`.
- **Every operation whose NAMS route takes a user takes a user ID**, null for
  every user; the overloads and constructors without one, such as
  `searchEntities(String)`, are removed. A blank user ID throws
  `IllegalArgumentException`.
- **`deleteUserMemory` completes when the memory is deleted**, and
  `UserMemoryDeletion.complete()` is removed.
- **Records have new components, and the client interfaces new abstract
  methods**: a record pattern names the components, and a custom
  implementation adds the methods.

### Added

- Entities, relationships and the graph in `longTerm()`, with bulk writes, and
  `ontology()`, `workspace()`, `skills()` and `reviews()`; trace operations,
  Cypher, and API keys in `auth()`.
- `workspaceId` and `tokenProvider`, an exception per REST status under
  `MemoryServiceException`, and retries (`maxRetries`, `maxRetryWait`).
- `NewApiKey` has `expiresInMinutes`, 5 through 1440, and takes
  `ApiKeyCategory.LIFECYCLE`. `createApiKey` and `rotateApiKey` return the
  key's `expiresAt`.
- `workspace().create` takes a `NewWorkspace`, whose `deleteAfterMinutes`, 5
  through 1440, sets a deadline. `Workspace` returns it as `deleteAt`.

### Changed

- The await default is 300 seconds, up from 30.
- A REST failure reads `<operation> failed: HTTP <status>: <code>: <text>`.
