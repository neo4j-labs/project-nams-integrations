# R Client — neo4j.nams

R client for the [Neo4j Agent Memory Service (NAMS)](https://memory.neo4jlabs.com), providing short-term, long-term, and reasoning memory operations via R6 classes and httr2.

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

# Connect to the hosted service
mem <- MemoryClient$new(endpoint = "https://memory.neo4jlabs.com/v1", api_key = "nams_...")
mem$connect()

# Short-term memory
conv <- mem$short_term$create_conversation("alice")
mem$short_term$add_message(conv$id, "user", "Hello, world!")
history <- mem$short_term$get_conversation(conv$id)

# Long-term memory
entity <- mem$long_term$add_entity("Alice Johnson", "person", description = "A researcher")
results <- mem$long_term$search_entities("Alice")

# Reasoning memory
trace <- mem$reasoning$start_trace(conv$id, "Analyze data")
step <- mem$reasoning$add_step(trace$id, thought = "Fit a linear model", action = "lm")
mem$reasoning$record_tool_call(step$id, "lm", list(formula = "y ~ x"))
mem$reasoning$complete_trace(trace$id, outcome = "Analysis complete", success = TRUE)

# Skills distilled from memory (REST only)
run <- mem$skills$generate(skill_scope("conversations", conversation_ids = conv$id))
mem$skills$get_run(run$run_id)$status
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
| A user token, an Admin API key or a Lifecycle API key | `create()` |
| A user token or an Admin API key | `get()`, `list_archives()`, `list_members()`, `get_database()` |
| As above, a Workspace API key created with `allow_provision`, or the Lifecycle API key that created the workspace | `provision()`, `reprovision()` |
| A user token, the API key that created the workspace, or an Admin API key when no key is on record as its creator | `delete()` |
| A user token | every other method: `rename()`, `invite_member()`, `remove_member()`, `list_invitations()`, `revoke_invitation()`, `accept_invitation()`, `decline_invitation()`, `leave()`, `switch_database()`, `test_database_connection()`, `reveal_database_credentials()`, `set_resolution_config()`, `set_relations_config()` |

On a workspace, the caller must also be an owner or admin, or an owner to
`delete()` it; reading the resolution and relations settings needs only
membership. `set_resolution_config()` and `set_relations_config()` take a
named list as the get methods return it; a field left out takes NAMS's
default, not its stored value. `database_connection()` builds the external
Neo4j that `switch_database()` and `test_database_connection()` take. A
`switch_database("managed")` whose database is still starting returns
`retry = TRUE`: the workspace is managed already, and `provision()`
continues the work.

NAMS records which API key created a workspace, and a key rotated from it
counts as the same key. An Admin API key provisions every workspace that its
user administers, but does not delete one that another key created. No key is on
record for a workspace that a user made, that NAMS made at sign-in, or that is
older than the record. A Lifecycle API key reads no memory, so `connect()` stops
with a `nams_forbidden_error`: call the methods without it.

`create()` takes `delete_after_minutes`, a whole number from 5 to 1440, for a
temporary workspace; another value stops with a `nams_validation_error` before
any request. `create()`, `get()` and `list()` return the deadline as
`delete_at`. Once it has passed, NAMS deletes the workspace in any status, with
its database and no snapshot, and revokes its API keys. NAMS looks for such
workspaces about once an hour, so one can live longer. A switch to an external
database removes the deadline.

A Lifecycle API key must send a deadline: without one NAMS answers 400
`invalid_delete_after_minutes` (a `nams_bad_request_error`). A self-hosted NAMS
answers a deadline with 409 `managed_provisioning_disabled` (a
`nams_conflict_error`), so a Lifecycle API key creates no workspace there. A
deleted workspace keeps its name, and NAMS answers 409 `name_taken` when its
owner uses that name again: give each temporary workspace a name of its own.

NAMS 2.5.0, as released, and earlier releases ignore `delete_after_minutes`, so
the workspace lives until you delete it and comes back without `delete_at`. They
have no Lifecycle API keys, and `delete()` needs a user token there.

A user token is an access token of the deployment's identity provider, as the
console sends it, or a NAMS access token that `auth$refresh_access_token()`
returns. Pass it as `api_key`, or return it from `token_provider` to replace
it when it expires. Name the workspace of an identity-provider token with
`workspace_id`; a NAMS access token acts on the workspace that it was issued
for. The SDK has no sign-in flow.

`reveal_database_credentials()` returns the database password. The client
logs no request or response body, and an error carries only NAMS's error
body: keep the result out of your logs too.

### API keys

`mem$auth` manages the caller's API keys, on REST only. NAMS decides which
credential may call each method, and refuses another with 403 (a
`nams_forbidden_error`):

| Credential | Methods |
|---|---|
| A user token or an Admin API key | `list_api_keys()`, `revoke_api_key()` |
| A user token, or an API key that does not expire before the new key: an Admin API key, or a Lifecycle API key for a workspace that it created | `create_api_key()` |
| A user token, or an Admin API key for itself only | `reveal_api_key()` |
| A user token | `rotate_api_key()` |

No API key can rotate a key, itself included, and revealing another key needs a
user token. A Workspace API key, a Lifecycle API key and an MCP OAuth token can
reveal and rotate no key. The user token is the one that [workspace
administration](#workspace-administration) needs; the NAMS console manages the
same keys.

`create_api_key()` takes a category: `"workspace"`, `"admin"` or `"lifecycle"`.
A Lifecycle API key creates, provisions and deletes workspaces, and creates
Workspace API keys for those that it created, but reads and writes no memory.
Only a user token or an Admin API key can create one. Each workspace that a
Lifecycle API key creates needs [a deadline](#workspace-administration).

A new key lives 90 days, or `expires_in_minutes`, a whole number from 5 to
1440; another value stops with a `nams_validation_error` before any request.
`create_api_key()` and `rotate_api_key()` return the key's `expires_at`, and a
rotated key gets the lifetime of the key that it replaces, from the start. An
API key cannot create a key that expires after it does, so an Admin or Lifecycle
API key that expires passes an `expires_in_minutes` that ends sooner: NAMS
answers a longer one, or none, with 400 `invalid_expires_in_minutes` (a
`nams_bad_request_error`).

NAMS 2.5.0, as released, and earlier releases support neither: they ignore
`expires_in_minutes`, so the key lives 90 days and comes back without
`expires_at`, and they answer the category `lifecycle` with 400.

### Ontologies

`mem$ontology` manages the ontologies that extraction validates against, on
REST only: on the bridge transport each method stops with a
`nams_rest_only_error`. Its methods are `list()`, `get()`, `get_version()`, `get_active()`,
`clone_template()`, `create()`, `update()`, `activate()`, `delete()`,
`import_document()`, `diff()`, `migrate()`, `get_migration()`,
`list_pending_types()` and `map_pending_type()`.
A schema is a list named as NAMS names its fields:

```r
mem <- MemoryClient$new(endpoint = "https://memory.neo4jlabs.com/v1", api_key = "nams_...")
v1 <- mem$ontology$clone_template("conservation")
v2 <- mem$ontology$update(v1$ontology_id, v1$document, validation_mode = "strict")
mem$ontology$diff(v1$ontology_id, 1L, 2L)$entity_types$added
```

A type that extraction meets and the active version does not declare is a
pending type: `list_pending_types()` lists those of the active version, and
`list_pending_types(ontology_id = ...)` those of every version of one
ontology; a blank `ontology_id` stops with a `nams_validation_error` before any
request. `map_pending_type(ontology_id, pending_type_id, target)` makes the
type an extraction alias of a declared entity type in a new revision, which is
not active until `activate()` binds it.

### Entity resolution review

`mem$reviews` works the queue of entity pairs that NAMS's resolver found
alike but did not merge, on REST only: on the bridge transport each method
stops with a `nams_rest_only_error`. `list()` reads one page of pending,
decided or skipped pairs, `get_stats()` counts them, `decide()` confirms,
rejects, redirects (`"merge_into"`) or skips one pair, and `reopen()` undoes
a decision, reversing its merge. `decide()` and `reopen()` take the pair's
`source_id` and `target_id`, as `list()` returns them, or as
`long_term$bulk_add_entities()` reports an entity that NAMS queued for review
(its `id` and `duplicate_of`).

### Deleting all memory

`mem$clear_all_data()` deletes the memory of the whole workspace, for every
user: conversations and their messages, reasoning traces, steps and tool
calls, entities with their aliases, relationships and feedback, and skills. It
asks for no confirmation. The ontology, settings, members and API keys stay.
The key needs the `memory:write` and `entities:write` scopes. NAMS deletes in
batches, and the client sends `DELETE /v1/memory/all` again until NAMS answers
`deleted`. Each round can take up to about a minute, so its request times out
after 60 seconds, or after the client's `timeout` when that is longer.

### Per-user memory

On REST, every method whose NAMS operation takes a user has a `user_id`
argument. A read with a user returns only that user's memory, so shared
entities are left out; a read without one returns every user's memory and the
shared one. An entity's `user_id` is the user whose memory holds it, and
`NULL` on a shared one. A create with a user puts the entity in that user's
memory, and without one shares it. `user_id` scopes data for a trusted
backend; it is not access control. A blank `user_id` stops with a
`nams_validation_error`, and on the bridge transport any `user_id` but
`create_conversation()`'s stops with a `nams_rest_only_error`.

```r
mem$long_term$add_entity("Acme", "organization", user_id = "alice")
mine <- mem$long_term$search_entities("Acme", user_id = "alice")
```

`mem$delete_user_memory("alice")` deletes everything stored for one user: the
conversations created with that `user_id`, with everything they own, and the
entities in that user's memory, with their aliases and relationships. Shared
entities and other users' memory stay. NAMS deletes in batches, and the client
sends `DELETE /v1/memory` again until NAMS answers `deleted`; the result
counts what every call deleted.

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

A write whose type the active ontology does not declare, or that lacks a
property the ontology requires, is a `nams_unprocessable_entity_error` with
the `code` `schema_violation`; `body` holds the rest of what NAMS reports,
such as `declared_types`.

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
uv run pytest -m "bronze or silver or gold" --bridge-url http://localhost:3001 -v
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
│   ├── ontology.R        # OntologyClient (15 methods)
│   ├── reviews.R         # ReviewsClient (4 methods)
│   ├── skills.R          # SkillsClient (17 methods), skill_scope() and skill_edit_op()
│   └── workspace.R       # WorkspaceClient (25 methods) and database_connection()
├── tests/testthat/       # Unit tests
├── DESCRIPTION
└── NAMESPACE
```

## Dependencies

- **httr2** (>= 1.0.0) — HTTP client
- **R6** (>= 2.5.0) — Reference classes
- **jsonlite** (>= 1.8.0) — JSON serialization
- **openssl** — the SHA-256 of a review pair's id
