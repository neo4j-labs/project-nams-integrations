# Changelog

All notable changes to the Go module
`github.com/neo4j-labs/project-nams-integrations/sdks/go` are documented in
this file. The format is based on
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/) and this project
follows [Semantic Versioning](https://semver.org).

## [Unreleased]

## [1.0.1] - 2026-12-29

No change from 1.0.0. The six NAMS SDKs are released together, at one version.

## [1.0.0] - 2026-12-29

The module `github.com/neo4j-labs/project-nams-integrations/sdks/go` continues
the agent-memory TCK's Go client, at one version with the other NAMS SDKs. The
client calls NAMS over REST; its bridge transport runs the TCK conformance
suite.

### Breaking

- **Import `github.com/neo4j-labs/project-nams-integrations/sdks/go/nams`**,
  in place of `github.com/neo4j-labs/agent-memory-tck/clients/go/memory`.
- **The MCP handler is removed** (`Client.MCPHandler`, `MCPTools`,
  `MCPDispatch`, `MCPToolDefinition`). Use the hosted NAMS MCP server,
  `https://memory.neo4jlabs.com/mcp`.
- **Each method's options have a named type**, such as `AddMessageOption`;
  the `…Params` structs and `Config` are unexported and `WithNamespace` is
  removed. A call that passes `With…` options compiles as before.
- **`GetSimilarTraces` takes a `SimilarTracesInput`**, `DeleteConversation`
  returns a `*DeleteConversationResult`, and `GetRelatedEntities` a
  `*RelatedEntityList`.
- **List methods return one page**: `ListConversations` a `*ConversationPage`
  and `ListEntities` an `*EntityPage`, with `NextCursor`, and `ListTraces` a
  `*TracePage`, with `HasMore`. `ListTraces` sends no default limit (NAMS
  returns 20), where it sent 100.
- **Times are `FlexTime` or `*FlexTime`**, not strings, and
  `AccessTokenPair.ExpiresIn` is an `*int`.
- **`AgentStep`, `ReasoningTrace`, `ReasoningStep`, `ToolCall` and
  `AuthenticationError` have new fields**: name the fields in a literal.
- **REST no longer converts the keys of user data** (metadata, Cypher
  `Params`, `Rows` and `Stats`) between snake_case and camelCase. Metadata
  stored earlier under a multi-word key reads back in camelCase (`sourceApp`).
- **Conversation and message metadata is `Metadata`, a
  `map[string]string`.**
- **On REST a tool call's `Arguments` and `Result` are empty**; read NAMS's
  `Input` and `Output`.
- **`CreateAPIKeyInput` has a `Category` and no `Scopes`**, and `ListAPIKeys`
  and `RevealAPIKey` take no workspace ID.
- **The bridge transport returns a `*NotSupportedError`** for what the TCK
  bridge protocol lacks, a user included, except on `CreateConversation`.

### Added

- `Client.Ontology`, `Client.Workspace`, `Client.Skills` and `Client.Reviews`,
  bulk writes and user memory deletion. The reasoning methods work on REST.
- `WithUserID` on every method whose NAMS operation takes a user,
  `WithWorkspaceID`, failure kinds for `errors.Is`, and retries
  (`WithMaxRetries`, `WithMaxRetryWait`).
- `CreateAPIKeyInput` has `ExpiresInMinutes`, from 5 to 1440, and takes
  `APIKeyCategoryLifecycle`. `CreateAPIKey` and `RotateAPIKey` return the key's
  `ExpiresAt`.
- `Workspace.Create` takes a `CreateWorkspaceInput`, whose `DeleteAfterMinutes`,
  from 5 to 1440, sets a deadline, and returns it as `DeleteAt`, which `Get` and
  `List` also return.

### Changed

- **REST `ClearAllData` deletes all memory of the workspace**, for every user.
  It sent nothing before.
- A REST failure reads `<method> failed: HTTP <status>: <code>: <text>`.

### Fixed

- REST `RecordToolCall`, `RefreshAccessToken` and `SearchMessages` work
  against NAMS. REST reads fill message and mention times, relationship types
  and graph edge ends, which were unset.
- `WithHeaders` copies the map it is given.
