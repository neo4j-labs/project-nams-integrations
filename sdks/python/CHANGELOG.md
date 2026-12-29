# Changelog

All notable changes to the `neo4j-nams` PyPI package are documented in this
file. The format is based on
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/) and this project
follows [Semantic Versioning](https://semver.org).

## [Unreleased]

## [1.0.1] - 2026-12-29

1.0.1 is the first version of `neo4j-nams` on PyPI: 1.0.0 was not published
there. 1.0.1 has the changes listed under 1.0.0.

## [1.0.0] - 2026-12-29

`neo4j-nams` continues the agent-memory TCK's Python client,
`neo4j-agent-memory-client`, at one version with the other NAMS SDKs. The
async client calls NAMS over REST; its bridge transport runs the TCK
conformance suite.

### Breaking

- **Install `neo4j-nams` and import `neo4j_nams`**, in place of
  `neo4j-agent-memory-client` and `neo4j_agent_memory_client`.
- **List methods return one page**: `list_conversations` a
  `ConversationPage` and `list_entities` an `EntityPage`, with `next_cursor`,
  and `list_traces` a `TracePage`, with `has_more`. `list_traces` sends no
  default limit (NAMS returns 20), where it sent 100.
- **`get_related_entities` returns a `RelatedEntityList`** (`entities`,
  `truncated`).
- **REST no longer converts the keys of user data** (metadata, Cypher
  parameters, rows and stats) between snake_case and camelCase.
- **Conversation and message metadata is `dict[str, str]`**; another value
  raises `ValidationError`.
- **On REST a tool call's `result` is None**; read NAMS's `input` and
  `output`.
- **`create_api_key(label, category, ...)` takes no `scopes`**, and
  `list_api_keys()` and `reveal_api_key(key_id)` take no workspace ID.
- **`AccessTokenPair.expires_in` is `int | None`**, None after a REST
  refresh, where it was 0.
- **The bridge transport raises `NotSupportedError`** for what the TCK bridge
  protocol lacks, a user included, except on `create_conversation`.

### Added

- `client.ontology`, `client.workspace`, `client.skills` and `client.reviews`,
  bulk writes and user memory deletion. The reasoning methods work on REST.
- `user_id` on every method whose NAMS operation takes one, `workspace_id`, an
  error class per REST status, and retries (`max_retries`, `max_retry_wait`).
- `create_api_key` takes `expires_in_minutes`, from 5 to 1440, and the category
  `"lifecycle"`, and like `rotate_api_key` returns the key's `expires_at`.
- `workspace.create` takes `delete_after_minutes`, from 5 to 1440, and returns
  the deadline as `delete_at`, which `get` and `list` also return.

### Changed

- **REST `clear_all_data()` deletes all memory of the workspace**, for every
  user. It sent nothing before.
- A REST failure reads `<method> failed: HTTP <status>: <code>: <text>`.

### Fixed

- REST `record_tool_call`, `refresh_access_token` and `search_messages`, and
  the LangGraph `MemoryCheckpointSaver`, work against NAMS. REST reads fill
  relationship types and mention times, which were unset.
