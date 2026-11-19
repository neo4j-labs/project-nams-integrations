# R Client — neo4j.nams

R client for neo4j-agent-memory, providing short-term, long-term, and reasoning memory operations via R6 classes and httr2.

## Installation

```r
# Install dependencies
install.packages(c("httr2", "R6", "jsonlite"))

# Install from source (from repo root)
install.packages("sdks/rlang/neo4j.nams", repos = NULL, type = "source")

# Or using devtools
devtools::install("sdks/rlang/neo4j.nams")
```

## Usage

```r
library(neo4j.nams)

# Connect to a memory service endpoint
mem <- MemoryClient$new(endpoint = "http://localhost:3001")
mem$connect()

# Short-term memory
msg <- mem$short_term$add_message("session-1", "user", "Hello, world!")
conv <- mem$short_term$get_conversation("session-1")

# Long-term memory
entity <- mem$long_term$add_entity("Alice", "PERSON", description = "A researcher")
results <- mem$long_term$search_entities("Alice")

# Reasoning memory
trace <- mem$reasoning$start_trace("session-1", "Analyze data")
step <- mem$reasoning$add_step(trace$id, thought = "Running regression")
mem$reasoning$record_tool_call(step$id, "lm", list(formula = "y ~ x"))
mem$reasoning$complete_trace(trace$id, outcome = "Analysis complete", success = TRUE)

# Skills distilled from memory (REST only)
run <- mem$skills$generate(skill_scope("conversations", conversation_ids = "conv-1"))
mem$skills$get_run(run$runId)$status
```

### Workspace

A workspace API key is bound to its workspace and needs no `workspace_id`;
NAMS refuses another one with 403. An account-wide (admin) key names the
workspace that it acts on with `MemoryClient$new(..., workspace_id = "...")`,
or the `MEMORY_WORKSPACE_ID` environment variable when the argument is
`NULL`. The REST transport sends it as the `X-Workspace-Id` header on every
request but those that act on the account: `auth`, and the `workspace`
methods `create()`, `list()`, `list_my_invitations()`, `accept_invitation()`,
`decline_invitation()` and `leave()`. Without one, NAMS
refuses an admin key's workspace calls with 400 `workspace_id required`, and
`connect()` stops with a `nams_bad_request_error`. One client acts on one
workspace; the bridge transport sends none. An `X-Workspace-Id` in `headers`
wins, and goes on every request.

### Workspace administration

`mem$workspace` creates and provisions workspaces, and manages their members,
invitations, database and settings. Its methods are REST only: the bridge
transport stops with a `nams_rest_only_error`. NAMS decides which credential
may call each one, and refuses another with 403 (a `nams_forbidden_error`):

| Credential | Methods |
|---|---|
| Any | `list()`, `list_my_invitations()`, `get_resolution_config()`, `get_relations_config()` |
| A user token or an Admin API key | `create()`, `get()`, `list_archives()`, `list_members()`, `get_database()` |
| As above, or a Workspace API key created with `allow_provision` | `provision()`, `reprovision()` |
| A user token | every other method: `rename()`, `delete()`, `invite_member()`, `remove_member()`, `list_invitations()`, `revoke_invitation()`, `accept_invitation()`, `decline_invitation()`, `leave()`, `switch_database()`, `test_database_connection()`, `reveal_database_credentials()`, `set_resolution_config()`, `set_relations_config()` |

On a workspace, the caller must also be an owner or admin, or an owner to
`delete()` it; reading the resolution and relations settings needs only
membership. `set_resolution_config()` and `set_relations_config()` take a
named list as the get methods return it; a field left out takes NAMS's
default, not its stored value. `database_connection()` builds the external
Neo4j that `switch_database()` and `test_database_connection()` take.

A user token is an access token of the deployment's identity provider, as the
console sends it, or a NAMS access token that `auth$refresh_access_token()`
returns. Pass it as `api_key`, or return it from `token_provider` to replace
it when it expires. Name the workspace of an identity-provider token with
`workspace_id`; a NAMS access token acts on the workspace that it was issued
for. The SDK has no sign-in flow.

`reveal_database_credentials()` returns the database password. The client
logs no request or response body, and an error carries only NAMS's error
body: keep the result out of your logs too.

### Deleting all memory

`mem$clear_all_data()` deletes the memory of the whole workspace, for every
user: conversations and their messages, reasoning traces, steps and tool
calls, entities with their aliases, relationships and feedback, and skills. It
asks for no confirmation. The ontology, settings, members and API keys stay.
The key needs the `memory:write` and `entities:write` scopes. NAMS deletes in
batches, and the client sends `DELETE /v1/memory/all` again until NAMS answers
`deleted`. Each round can take up to about a minute, so its request times out
after 60 seconds, or after the client's `timeout` when that is longer.

## Errors and retries

A failed REST call raises a condition of class `nams_error`. A 401 is a
`nams_authentication_error`, and a 403 is a `nams_forbidden_error` that is
also a `nams_authentication_error`. Any other failure is a
`nams_transport_error`, with a more specific class first for these statuses:

| Status | Class |
| --- | --- |
| 400 | `nams_bad_request_error` |
| 400 `invalid_limit` | `nams_invalid_limit_error`, also a `nams_bad_request_error`, with `max`, the largest limit the service accepts |
| 409 | `nams_conflict_error` |
| 422 | `nams_unprocessable_entity_error` |
| 424 | `nams_external_database_error` |
| 429 | `nams_rate_limit_error` |
| 503 | `nams_service_unavailable_error` |

Each condition carries `status` and `body`, the parsed response. A
`nams_transport_error` also carries `code`, the NAMS error code such as
`database_busy`, and `retry_after`, the `Retry-After` header in seconds
(`NULL` when there is none, or when it is an HTTP date). Its message reads
`<method> failed: HTTP <status>: <code>: <text>`, leaving out the code and
text when the body has neither.

```r
tryCatch(
  mem$short_term$list_conversations(),
  nams_conflict_error = function(e) message("conflict: ", e$code),
  nams_error = function(e) stop(e)
)
```

The REST transport sends a request again, at most `max_retries` times
(default 2, `MemoryClient$new(..., max_retries = 0)` turns it off), in two
cases:

- NAMS refused it before acting and said when to try again: 409
  `database_busy`, 429 `rate_limited`, or 503 `writes_paused` or
  `user_partition_not_ready`, each with `Retry-After`. The client waits that
  long, unless it is longer than `max_retry_wait` seconds (default 120); then
  the call fails at once with `retry_after` set. This applies to every
  method, POST included.
- A GET, PUT or DELETE timed out or lost its connection. The client waits
  0.5s, then 1s. A POST is not sent again, because NAMS may have acted on it.

Nothing else is retried: not a 429 with another code, not a 5xx, and not a
refusal without `Retry-After`, whatever the method. An interrupt (Ctrl-C)
stops a request in flight and the wait before a retry. The bridge transport
never retries.

## Running the Conformance Server

The conformance server bridges the Python TCK test suite to the R client via HTTP:

```bash
# Prerequisites
install.packages(c("plumber", "httr2", "R6", "jsonlite"))

# Start the server (from sdks/rlang/conformance/)
cd sdks/rlang/conformance
MEMORY_ENDPOINT=http://localhost:3001 Rscript server.R
```

## Running TCK Tests

```bash
# Start Neo4j and the bridge server first, then:
cd sdks/rlang/conformance
MEMORY_ENDPOINT=http://localhost:3001 Rscript server.R

# In another terminal, run TCK tests against the R conformance server:
uv run pytest -m bronze --bridge-url http://localhost:3001 -v
```

## Package Structure

```
neo4j.nams/
├── R/
│   ��── transport.R       # HttpTransport R6 class
│   ├── models.R          # Parse helpers for wire-format JSON
│   ├── memory_client.R   # MemoryClient (composes sub-clients)
│   ├── short_term.R      # ShortTermMemory (6 methods)
│   ├── long_term.R       # LongTermMemory (9 methods)
│   ├── reasoning.R       # ReasoningMemory (8 methods)
│   ├── skills.R          # SkillsClient (14 methods) and skill_scope()
│   └── workspace.R       # WorkspaceClient (25 methods) and database_connection()
├── tests/testthat/       # Unit tests
├── DESCRIPTION
└── NAMESPACE
```

## Dependencies

- **httr2** (>= 1.0.0) — HTTP client
- **R6** (>= 2.5.0) — Reference classes
- **jsonlite** (>= 1.8.0) — JSON serialization
