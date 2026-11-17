# neo4j.nams (development version)

## Breaking changes

* `mcp_tools()`, `mcp_dispatch()` and `register_memory_tools()` are removed.
  They gave an application's own LLM a copy of 12 memory tools, with inputs
  that differ from the hosted tools. Connect agents to the hosted NAMS MCP
  server at `https://memory.neo4jlabs.com/mcp` instead.
* User data keeps its keys in both directions on the REST transport. It maps
  the fields of each operation by the names in the pinned spec, and no longer
  converts every key between snake_case and camelCase. Conversation and
  message metadata, Cypher `params`, and tool-call `arguments` and `result`
  are sent as written, so a metadata key `source_app` is stored as
  `source_app` and a query that uses `$user_id` gets its parameter. Metadata
  and Cypher `rows` come back as stored, so a key `traceId` reads back as
  `traceId`, not `trace_id`. Metadata that an earlier version stored with a
  multi-word key was stored in camelCase (`sourceApp`), and now reads back
  that way. Cypher `stats` come back as NAMS sends them.
* `snake_to_camel()` and `camel_to_snake()` are removed. The REST transport
  no longer uses them.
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

## New features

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
* `auth$rotate_api_key(key_id)` mints a key with the label and scopes of the
  key `key_id`, revokes that key, and returns the new key with its plaintext.

## Minor improvements

* A REST failure's message gives the method, the status and the service's
  code and text, `<method> failed: HTTP <status>: <code>: <text>`, in place of
  the raw response body; the code and text are left out when the body has
  neither. A 401 or 403 from a call reads the same way instead of
  `Authentication failed: <status>`; `connect()` and the bridge transport keep
  their messages.
