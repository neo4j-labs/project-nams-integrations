# neo4j-nams

Python client for the Neo4j Agent Memory Service. Speaks both the TCK bridge
protocol (POST `/{snake_case_method}`) and the hosted REST API at
`https://memory.neo4jlabs.com/v1` from a single API.

```bash
pip install neo4j-nams
# or
uv add neo4j-nams
```

## Usage

```python
import asyncio
from neo4j_nams import MemoryClient


async def main():
    async with MemoryClient(
        endpoint="https://memory.neo4jlabs.com/v1",
        api_key="nams_...",
    ) as client:
        conv = await client.short_term.create_conversation(user_id="alice")
        await client.short_term.add_message(conv.id, "user", "Hello!")
        ctx = await client.short_term.get_context(conv.id)


asyncio.run(main())
```

### Workspace

A workspace API key is bound to its workspace and needs no `workspace_id`;
NAMS refuses another one with 403. An account-wide (admin) key names the
workspace that it acts on with `MemoryClient(..., workspace_id="...")`, or
the `MEMORY_WORKSPACE_ID` environment variable when the argument is `None`.
The REST transport sends it as the `X-Workspace-Id` header on every request
but those that act on the account: `client.auth`, and the `client.workspace`
methods `create`, `list`, `list_my_invitations`, `accept_invitation`,
`decline_invitation` and `leave`. Without one, NAMS
refuses an admin key's workspace calls with 400 `workspace_id required`, and
`connect()` raises `BadRequestError`. One client acts on one workspace; the
bridge transport sends none. An `X-Workspace-Id` entry in `headers` wins, and
goes on every request.

### Workspace administration

`client.workspace` creates and provisions workspaces, and manages their
members, invitations, database and settings. Its methods are REST only: the
bridge transport raises `NotSupportedError`. NAMS decides which credential may
call each one, and refuses another with 403 (`ForbiddenError`):

| Credential | Methods |
|---|---|
| Any | `list`, `list_my_invitations`, `get_resolution_config`, `get_relations_config` |
| A user token, an Admin API key or a Lifecycle API key | `create` |
| A user token or an Admin API key | `get`, `list_archives`, `list_members`, `get_database` |
| As above, a Workspace API key created with `allow_provision`, or the Lifecycle API key that created the workspace | `provision`, `reprovision` |
| A user token, the API key that created the workspace, or an Admin API key when no key is on record as its creator | `delete` |
| A user token | every other method |

On a workspace, the caller must also be an owner or admin, or an owner to
`delete` it; reading the resolution and relations settings needs only
membership.

NAMS records which API key created a workspace, and a key rotated from it
counts as the same key. An Admin API key provisions every workspace that its
user administers, but does not delete one that another key created. No key is on
record for a workspace that a user made, that NAMS made at sign-in, or that is
older than the record. A Lifecycle API key reads no memory, so `connect()`, and
with it `async with MemoryClient(...)`, raises `ForbiddenError`: call the
methods without it, and then `close()`.

`create` takes `delete_after_minutes`, a whole number from 5 to 1440, for a
temporary workspace; another value raises `ValidationError` before any request.
`create`, `get` and `list` return the deadline as `delete_at`. Once it has
passed, NAMS deletes the workspace in any status, with its database and no
snapshot, and revokes its API keys. NAMS looks for such workspaces about once an
hour, so one can live longer. A switch to an external database removes the
deadline.

A Lifecycle API key must send a deadline: without one NAMS answers 400
`invalid_delete_after_minutes` (`BadRequestError`). A self-hosted NAMS answers a
deadline with 409 `managed_provisioning_disabled` (`ConflictError`), so a
Lifecycle API key creates no workspace there. A deleted workspace keeps its
name, and NAMS answers 409 `name_taken` when its owner uses that name again:
give each temporary workspace a name of its own.

NAMS 2.5.0, as released, and earlier releases ignore `delete_after_minutes`, so
the workspace lives until you delete it and comes back without `delete_at`. They
have no Lifecycle API keys, and `delete` needs a user token there.

A user token is an access token of the deployment's identity provider, as the
console sends it, or a NAMS access token that `auth.refresh_access_token`
returns. Pass it as `api_key`, or return it from `token_provider` to replace
it when it expires. Name the workspace of an identity-provider token with
`workspace_id`; a NAMS access token acts on the workspace that it was issued
for. The SDK has no sign-in flow.

`reveal_database_credentials` returns the database password. The client logs
no request or response body, and an error carries only NAMS's error body:
keep the result out of your logs too.

### API keys

`client.auth` manages the caller's API keys, on REST only. NAMS decides which
credential may call each method, and refuses another with 403
(`ForbiddenError`):

| Credential | Methods |
|---|---|
| A user token or an Admin API key | `list_api_keys`, `revoke_api_key` |
| A user token, or an API key that does not expire before the new key: an Admin API key, or a Lifecycle API key for a workspace that it created | `create_api_key` |
| A user token, or an Admin API key for itself only | `reveal_api_key` |
| A user token | `rotate_api_key` |

No API key can rotate a key, itself included, and revealing another key needs a
user token. A Workspace API key, a Lifecycle API key and an MCP OAuth token can
reveal and rotate no key. The user token is the one that [workspace
administration](#workspace-administration) needs; the NAMS console manages the
same keys.

`create_api_key` takes a category: `workspace`, `admin` or `lifecycle`. A
Lifecycle API key creates, provisions and deletes workspaces, and creates
Workspace API keys for those that it created, but reads and writes no memory.
Only a user token or an Admin API key can create one. Each workspace that a
Lifecycle API key creates needs [a deadline](#workspace-administration).

A new key lives 90 days, or `expires_in_minutes`, a whole number from 5 to
1440; another value raises `ValidationError` before any request.
`create_api_key` and `rotate_api_key` return the key's `expires_at`, and a
rotated key gets the lifetime of the key that it replaces, from the start. An
API key cannot create a key that expires after it does, so an Admin or Lifecycle
API key that expires passes an `expires_in_minutes` that ends sooner: NAMS
answers a longer one, or none, with 400 `invalid_expires_in_minutes`
(`BadRequestError`).

NAMS 2.5.0, as released, and earlier releases support neither: they ignore
`expires_in_minutes`, so the key lives 90 days and comes back without
`expires_at`, and they answer the category `lifecycle` with 400.

### Deleting all memory

`await client.clear_all_data()` deletes the memory of the whole workspace,
for every user: conversations and their messages, reasoning traces, steps and
tool calls, entities with their aliases, relationships and feedback, and
skills. It asks for no confirmation. The ontology, settings, members and API
keys stay. The key needs the `memory:write` and `entities:write` scopes. NAMS
deletes in batches, and the client sends `DELETE /v1/memory/all` again until
NAMS answers `deleted`. Each round can take up to about a minute, so its
request times out after 60 seconds, or after the client's `timeout` when that
is longer.

### Per-user memory

On REST, every method whose NAMS operation takes a user has a keyword-only
`user_id`. A read with a user returns only that user's memory, so shared
entities are left out; a read without one returns every user's memory and the
shared one. `Entity.user_id` is the user whose memory holds the entity, and
`None` on a shared one. A create with a user puts the entity in that user's
memory, and without one shares it. `user_id` scopes data for a trusted
backend; it is not access control. A blank `user_id` raises
`ValidationError`, and any `user_id` but `create_conversation`'s raises
`NotSupportedError` on the bridge transport.

```python
await client.long_term.add_entity("Acme", "organization", user_id="alice")
mine = await client.long_term.search_entities("Acme", user_id="alice")
```

`await client.delete_user_memory("alice")` deletes everything stored for one
user: the conversations created with that `user_id`, with everything they
own, and the entities in that user's memory, with their aliases and
relationships. Shared entities and other users' memory stay. NAMS deletes in
batches, and the client sends `DELETE /v1/memory` again until NAMS answers
`deleted`; the result counts what every call deleted.

### Ontologies

`client.ontology` manages the ontologies that extraction validates against,
on REST only: `list`, `get`, `get_version`, `get_active`, `clone_template`,
`create`, `update`, `activate`, `delete`, `import_document`, `diff`,
`migrate`, `get_migration`, `list_pending_types` and `map_pending_type`. A
migration runs as a job: poll `get_migration` until its `status` is
`completed` or `failed`.

A type that extraction meets and the active version does not declare is a
pending type: `list_pending_types()` lists those of the active version, and
`list_pending_types(ontology_id=...)` those of every version of one ontology;
a blank `ontology_id` raises `ValidationError` before any request.
`map_pending_type(ontology_id, pending_type_id, target)` makes the type an
extraction alias of a declared entity type in a new revision, which is not
active until `activate` binds it.

### Entity resolution review

`client.reviews` works the queue of entity pairs that NAMS's resolver found
alike but did not merge, on REST only: `list` reads one page of pending,
decided or skipped pairs, `get_stats` counts them, `decide` confirms,
rejects, redirects or skips one pair, and `reopen` undoes a decision,
reversing its merge. `decide` and `reopen` take the pair's `source_id` and
`target_id`, as `list` returns them, or as `bulk_add_entities` reports an
entity that NAMS queued for review (its `id` and `duplicate_of`).

## Errors and retries

A failed REST call raises a `TransportError` subclass, or an
`AuthenticationError` for a 401 or 403. Each carries `status_code` and `body`,
the parsed response. A `TransportError` also carries `code`, the NAMS error
code such as `database_busy`, and `retry_after`, the `Retry-After` header in
whole seconds (`None` when there is none, or when it is an HTTP date). The
message reads `<method> failed: HTTP <status>: <code>: <text>`, leaving out
the code and text when the body has neither; `connect()` and the bridge
transport keep their own messages.

| Status | Raises |
| --- | --- |
| 400 | `BadRequestError` |
| 400 `invalid_limit` | `InvalidLimitError`, a `BadRequestError` with `max`, the largest limit the service accepts |
| 401 | `AuthenticationError` |
| 403 | `ForbiddenError`, an `AuthenticationError` |
| 409 | `ConflictError` |
| 422 | `UnprocessableEntityError` |
| 424 | `ExternalDatabaseError` |
| 429 | `RateLimitError` |
| 503 | `ServiceUnavailableError` |
| other | `TransportError` |

A write whose type the active ontology does not declare, or that lacks a
property the ontology requires, raises `UnprocessableEntityError` with the
code `schema_violation`; `body` holds the rest of what NAMS reports, such as
`declared_types`.

`ValidationError` is raised by the client itself, before anything is sent.

The REST transport sends a request again, at most `max_retries` times
(default 2, `MemoryClient(..., max_retries=0)` turns it off), in two cases:

- NAMS refused it before acting and said when to try again: 409
  `database_busy`, 429 `rate_limited`, or 503 `writes_paused` or
  `user_partition_not_ready`, each with `Retry-After`. The client waits that
  long, unless it is longer than `max_retry_wait` seconds (default 120); then
  the call raises at once with `retry_after` set. This applies to every
  method, POST included.
- A GET, PUT or DELETE timed out or lost its connection. The client waits
  0.5s, then 1s. A POST is not sent again, because NAMS may have acted on it.

Nothing else is retried: not a 429 with another code, not a 5xx, and not a
refusal without `Retry-After`, whatever the method. Cancelling the task stops
a request in flight and the wait before a retry. The bridge transport never
retries.

## Conformance testing

`conformance/server.py` serves the TCK bridge protocol and answers each request
by calling this client, so the TCK tests the client. It is not part of the
published package.

```bash
# Terminal 1, from sdks/python: start the server in front of an upstream bridge
MEMORY_ENDPOINT=http://localhost:3001 TCK_BRIDGE_PORT=3002 uv run python -m conformance.server

# Terminal 2, from an agent-memory-tck checkout: run the TCK against it
uv run pytest -m "bronze or silver or gold" --bridge-url http://localhost:3002 -v
```

| Variable | Meaning |
|---|---|
| `MEMORY_ENDPOINT` | Required. The upstream the client calls: a bridge such as the TCK reference bridge, or a REST endpoint ending in `/v1`. |
| `MEMORY_API_KEY` | Optional. The bearer key the client sends upstream. |
| `TCK_BRIDGE_PORT` | The port the server listens on. Default 3001. |

The server replies 404 to an unknown method, 400 to a body that is not a JSON
object or lacks a required parameter, 501 when the client's transport does not
support the method, and 500 when the client raises any other error. The
`python-conformance` job in `.github/workflows/tck-tests.yml` runs TCK Bronze,
Silver and Gold through the server against the TCK reference bridge.

Distinct from the `neo4j-agent-memory` PyPI package (which is the reference
*adapter* used by the TCK). Use this client for production apps; use the
adapter inside the TCK reference adapter.
