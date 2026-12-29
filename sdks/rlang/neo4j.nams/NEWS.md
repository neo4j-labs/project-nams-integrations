# neo4j.nams 1.0.1

* 1.0.0 was not published to CRAN. 1.0.1 has the changes listed under 1.0.0.

# neo4j.nams 1.0.0

neo4j.nams continues the agent-memory TCK's R client, neo4j.memory, at one
version with the other NAMS SDKs. The client calls NAMS over REST; its bridge
transport runs the TCK conformance suite.

## Breaking changes

* Install and load neo4j.nams, in place of neo4j.memory. It needs R 4.1.0
  and httr2 1.1.0 or later.
* `mcp_tools()`, `mcp_dispatch()` and `register_memory_tools()` are removed.
  Use the hosted NAMS MCP server, `https://memory.neo4jlabs.com/mcp`.
* `snake_to_camel()` and `camel_to_snake()` are removed, and
  `parse_entity_list()` is `parse_entity_page()`.
* List methods return one page: `list_conversations()` and `list_entities()`
  with `next_cursor`, and `list_traces()` with `has_more`. `list_traces()`
  sends no default limit (NAMS returns 20), where it sent 100.
* `get_related_entities()` returns `list(entities, truncated)`.
* REST no longer converts the keys of user data (metadata, Cypher `params`,
  `rows` and `stats`) between snake_case and camelCase. Metadata stored
  earlier under a multi-word key reads back in camelCase (`sourceApp`).
* REST results name fields as the other SDKs do: graph edges `source` and
  `target`, history mentions `timestamp`, entity relationships `type`.
  `refresh_access_token()` returns `access_token`, not `token`, and
  `expires_in` is `NULL`.
* Conversation and message metadata holds strings only; another value stops
  with a `nams_validation_error`.
* On REST a tool call's `arguments` and `result` are empty; read NAMS's
  `input` and `output`.
* `create_api_key(label, category, ...)` takes no `scopes`, and
  `list_api_keys()` and `reveal_api_key(key_id)` take no workspace ID.
* The bridge transport stops with a `nams_rest_only_error` for what the TCK
  bridge protocol lacks, a `user_id` included, except on
  `create_conversation()`.

## New features

* `client$ontology`, `client$workspace`, `client$skills` and `client$reviews`,
  bulk writes and user memory deletion. The reasoning methods work on REST.
* `user_id` on every method whose NAMS operation takes one, `workspace_id`, a
  condition class per REST status, and retries (`max_retries`,
  `max_retry_wait`).
* `create_api_key()` takes `expires_in_minutes`, from 5 to 1440, and the
  category `"lifecycle"`, and like `rotate_api_key()` returns the key's
  `expires_at`.
* `workspace$create()` takes `delete_after_minutes`, from 5 to 1440, and returns
  the deadline as `delete_at`, which `get()` and `list()` also return.

## Minor improvements

* `clear_all_data()` on REST deletes all memory of the workspace, for every
  user. It sent nothing before.
* A REST failure reads `<method> failed: HTTP <status>: <code>: <text>`.

## Bug fixes

* REST `record_tool_call()`, `refresh_access_token()` and `search_messages()`
  work against NAMS.
