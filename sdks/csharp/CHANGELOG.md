# Changelog

All notable changes to the `Neo4j.Nams` NuGet package are documented in this
file. The format is based on
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/) and this project
follows [Semantic Versioning](https://semver.org).

## [Unreleased]

## [1.0.1] - 2026-12-29

1.0.0 was not published to NuGet. 1.0.1 has the changes listed under 1.0.0.

## [1.0.0] - 2026-12-29

`Neo4j.Nams` continues the agent-memory TCK's C# client, `Neo4j.AgentMemory`,
at one version with the other NAMS SDKs. The client calls NAMS over REST; its
bridge transport runs the TCK conformance suite.

### Breaking

- **Install `Neo4j.Nams` and use the namespace `Neo4j.Nams`**, in place of
  `Neo4j.AgentMemory`.
- **The `Neo4j.Nams.Mcp` namespace is removed** (`McpHandler`,
  `McpToolDefinition`). Use the hosted NAMS MCP server,
  `https://memory.neo4jlabs.com/mcp`.
- **Pass the `CancellationToken` as `ct:`.** New optional parameters come
  before it in most methods.
- **List methods return one page**: `ListConversationsAsync` a
  `ConversationPage` and `ListEntitiesAsync` an `EntityPage`, with
  `NextCursor`, and `ListTracesAsync` a `TracePage`, with `HasMore`.
  `ListTracesAsync` sends no default limit (NAMS returns 20), where it sent
  100.
- **`GetRelatedEntitiesAsync` returns a `RelatedEntityList`.**
- **REST no longer converts the keys of user data** (metadata, Cypher
  parameters, `Rows` and `Stats`) between snake_case and camelCase. Metadata
  stored earlier under a multi-word key reads back in camelCase (`sourceApp`).
- **Conversation and message metadata is `Dictionary<string, string>`.**
- **On REST a tool call's `Arguments` and `Result` are empty**; read NAMS's
  `Input` and `Output`.
- **`CreateApiKeyAsync(label, category, ...)` takes no `scopes`**, and
  `ListApiKeysAsync()` and `RevealApiKeyAsync(keyId)` take no workspace ID.
- **`AccessTokenPair.ExpiresIn` is an `int?`**, null after a REST refresh,
  where it was 0.
- **The bridge transport throws `NotSupportedException`** for what the TCK
  bridge protocol lacks, a user included, except on
  `CreateConversationAsync`.

### Added

- `MemoryClient.Ontology`, `Workspace`, `Skills` and `Reviews`, bulk writes and
  user memory deletion. The reasoning methods work on REST.
- `userId` on every method whose NAMS operation takes one, `WorkspaceId`, an
  exception per REST status, and retries (`MaxRetries`, `MaxRetryWait`).
- `CreateApiKeyAsync` takes `expiresInMinutes`, from 5 to 1440, and
  `ApiKeyCategory.Lifecycle`, and like `RotateApiKeyAsync` returns the key's
  `ExpiresAt`.
- `Workspace.CreateAsync` takes `deleteAfterMinutes`, from 5 to 1440, and returns
  the deadline as `DeleteAt`, which `GetAsync` and `ListAsync` also return.

### Changed

- **REST `ClearAllDataAsync` deletes all memory of the workspace**, for every
  user. It sent nothing before.
- A REST failure reads `<method> failed: HTTP <status>: <code>: <text>`.
- The `RestTransport` and `AuthenticationException` constructors take more
  optional parameters: rebuild a library built against an earlier version.

### Fixed

- REST `RecordToolCallAsync`, `RefreshAccessTokenAsync` and
  `SearchMessagesAsync` work against NAMS. REST reads fill message and mention
  times, relationship types and graph edge ends, which were unset.
