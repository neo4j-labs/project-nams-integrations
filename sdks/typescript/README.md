# @neo4j-labs/nams

![Neo4j Labs](https://img.shields.io/badge/Neo4j-Labs-6366F1?logo=neo4j)
![Status: Beta](https://img.shields.io/badge/Status-Beta-6366F1)
![Community Supported](https://img.shields.io/badge/Support-Community-6B7280)

> **Package installation.** Install with `npm install @neo4j-labs/nams`
> ([package page](https://www.npmjs.com/package/@neo4j-labs/nams)). The first
> release under this name is 1.0.1; releases up to 0.6.0 were published as
> [`@neo4j-labs/agent-memory`](https://www.npmjs.com/package/@neo4j-labs/agent-memory).
> Source lives with the other NAMS SDKs in
> [`neo4j-labs/project-nams-integrations`](https://github.com/neo4j-labs/project-nams-integrations/tree/main/sdks/typescript).

> TypeScript client for the Neo4j Agent Memory Service — short-term,
> long-term, and reasoning memory for AI agents, backed by Neo4j.

> ⚠️ **Neo4j Labs Project**
>
> This project is part of Neo4j Labs and is actively maintained, but not
> officially supported. There are no SLAs, backward-compatibility guarantees,
> or scheduled deprecation commitments. APIs may change without notice. For questions and support, please use
> the [Neo4j Community Forum](https://community.neo4j.com).
>
> The six SDKs in this repository share one version; the status badge above
> reflects this package's own maturity, not that of the other SDKs.

## ✨ Features

- Three memory subclients in one client: **short-term** (conversations,
  messages, three-tier context), **long-term** (entities, search,
  returned graph views), and **reasoning** (steps, traces,
  provenance, tool calls).
- Zero-config construction — reads `MEMORY_API_KEY` and
  `MEMORY_ENDPOINT` from the environment and defaults to the hosted
  service.
- Works in patched releases of Node.js 22, 24, and 26 or later, and in Bun,
  Deno, Cloudflare Workers, and Vercel Edge.
- Four framework integrations: Vercel AI SDK middleware, LangChain JS,
  Mastra, and AWS Strands Agents.
- Built-in request logging, request-id correlation, and edge-friendly
  `fetch`-only transports.
- TCK Bronze, Silver and Gold conformance verified by the
  [agent-memory-tck](https://github.com/neo4j-labs/agent-memory-tck)
  cross-language test suite.

## 📦 Installation

```bash
npm install @neo4j-labs/nams
```

Requires Node.js 22.23.4 or later in 22.x, 24.22.1 or later in 24.x, or
26.12.1 or later: earlier releases of these lines have CVE-2026-111497. This
README describes the current source; changes made since the last release are
listed under *Unreleased* in the [CHANGELOG](CHANGELOG.md).
The [source examples](examples)
build the SDK before installing their local `file:` dependency.

## 🚀 Quick start

Get an API key from [memory.neo4jlabs.com](https://memory.neo4jlabs.com),
export it as `MEMORY_API_KEY`, then:

```ts
import { MemoryClient } from "@neo4j-labs/nams";

const client = new MemoryClient();

const conv = await client.shortTerm.createConversation({ userId: "alice" });
await client.shortTerm.addMessage(conv.id, "user", "Hello!");

const entity = await client.longTerm.addEntity("Alice Johnson", "person", {
  description: "Software engineer working on graph memory.",
});

const ctx = await client.shortTerm.getContext(conv.id);
console.log(ctx.recentMessages, ctx.observations, ctx.reflections);
```

The client calls the hosted service, `https://memory.neo4jlabs.com/v1`, unless
`MEMORY_ENDPOINT` or the `endpoint` option names another one.

### On the edge

Edge runtimes differ in how they expose environment variables: Cloudflare
Workers pass bindings to the handler, while others (such as Vercel Edge) may
provide `process.env`. Pass the key explicitly, and `endpoint` for another
service than the hosted one:

```ts
export default {
  async fetch(req: Request, env: { MEMORY_API_KEY: string }) {
    const client = new MemoryClient({ apiKey: env.MEMORY_API_KEY });
    // ...
  },
};
```

### Deleting all memory

`await client.clearAllData()` deletes the memory of the whole workspace, for
every user: conversations and their messages, reasoning traces, steps and tool
calls, entities with their aliases, relationships and feedback, and skills. It
asks for no confirmation. The ontology, settings, members and API keys stay.
The key needs the `memory:write` and `entities:write` scopes. NAMS deletes in
batches, and the client sends `DELETE /v1/memory/all` again until NAMS answers
`deleted`. Each round can take up to about a minute, so its request times out
after 60 seconds, or after the client's `timeout` when that is longer.

### Per-user memory

On REST, every method whose NAMS operation takes a user has a `userId`
option. A read with a user returns only that user's memory, so shared
entities are left out; a read without one returns every user's memory and the
shared one. `Entity.userId` is the user whose memory holds the entity, and is
absent on a shared entity. A create with a user puts the entity in that user's
memory, and without one shares it. `userId` scopes data for a trusted backend;
it is not access control. A blank `userId` fails with `ValidationError`, and
any `userId` but `createConversation`'s fails with `NotSupportedError` on the
bridge transport.

```ts
await client.longTerm.addEntity("Acme", "organization", { userId: "alice" });
const mine = await client.longTerm.searchEntities("Acme", { userId: "alice" });
```

`await client.deleteUserMemory("alice")` deletes everything stored for one
user: the conversations created with that `userId`, with everything they own,
and the entities in that user's memory, with their aliases and relationships.
Shared entities and other users' memory stay. NAMS deletes in batches, and the
client sends `DELETE /v1/memory` again until NAMS answers `deleted`; the result
counts what every call deleted.

## 🧩 Integrations

All four ship as subpath exports. See each integration's
[example](https://github.com/neo4j-labs/project-nams-integrations/tree/main/sdks/typescript/examples) and how-to guide for a runnable walkthrough.

| Integration | Import | Example |
|---|---|---|
| **Vercel AI SDK** | `@neo4j-labs/nams/middleware/vercel-ai` | [`examples/vercel-ai`](https://github.com/neo4j-labs/project-nams-integrations/tree/main/sdks/typescript/examples/vercel-ai) |
| **LangChain JS** | `@neo4j-labs/nams/integrations/langchain` | [`examples/langchain`](https://github.com/neo4j-labs/project-nams-integrations/tree/main/sdks/typescript/examples/langchain) |
| **Mastra** | `@neo4j-labs/nams/integrations/mastra` | [`examples/mastra`](https://github.com/neo4j-labs/project-nams-integrations/tree/main/sdks/typescript/examples/mastra) |
| **AWS Strands** | `@neo4j-labs/nams/integrations/strands` | [`examples/strands`](https://github.com/neo4j-labs/project-nams-integrations/tree/main/sdks/typescript/examples/strands) |

Agents that speak MCP connect to the hosted NAMS MCP server at
`https://memory.neo4jlabs.com/mcp`.

## 📖 Documentation

- [TypeScript SDK landing page](https://neo4j.com/labs/agent-memory/sdks/typescript)
- [Start here: store and read back hosted memory](https://neo4j.com/labs/agent-memory/tutorials/hosted-quickstart-typescript)
- [Build an agent with memory](https://neo4j.com/labs/agent-memory/tutorials/first-agent-memory-typescript)
- [How-to guides](https://neo4j.com/labs/agent-memory/how-to/typescript) — authentication,
  edge deployment, error handling, observability, framework integrations
- [Concept: short-term vs long-term vs reasoning memory](https://neo4j.com/labs/agent-memory/explanation/memory-types)
- [Architecture overview](https://neo4j.com/labs/agent-memory/explanation/graph-architecture)
- [Troubleshooting](https://neo4j.com/labs/agent-memory/how-to/typescript/troubleshooting)

Full API reference (TypeDoc) is bundled with the docs site — see the
[TypeScript API reference](https://neo4j.com/labs/agent-memory/reference/typescript-api).

## 🔧 Configuration

The client accepts a small options bag:

```ts
new MemoryClient({
  endpoint: "https://memory.neo4jlabs.com/v1",  // falls back to MEMORY_ENDPOINT env, then to this
  apiKey: "nams_...",                            // falls back to MEMORY_API_KEY env
  workspaceId: "...",                            // falls back to MEMORY_WORKSPACE_ID env
  timeout: 30_000,                               // ms; default 30s
  maxRetries: 2,                                 // default 2; 0 turns retry off
  maxRetryWait: 120,                             // seconds; default 120
  signal: shutdown.signal,                       // an AbortSignal; aborts requests and retry waits
  headers: { "X-My-Trace": "..." },              // additional request headers
  logger: (event) => console.log(event),         // request/response/error events
});
```

`connect()` is optional — the first request acts as the implicit auth
check. Call it explicitly if you prefer fail-fast at startup.

### Workspace

A workspace API key is bound to its workspace and needs no `workspaceId`;
NAMS refuses another one with 403. An account-wide (admin) key names the
workspace that it acts on with `workspaceId`, which the REST transport sends
as the `X-Workspace-Id` header on every request but those that act on the
account: `client.auth`, and the `client.workspace` methods `create`, `list`,
`listMyInvitations`, `acceptInvitation`, `declineInvitation` and `leave`. Without one, NAMS refuses an admin key's workspace
calls with 400 `workspace_id required`, and `connect()` rejects with
`BadRequestError`. One client acts on one workspace; the bridge transport
sends none.

### Workspace administration

`client.workspace` creates and provisions workspaces, and manages their
members, invitations, database and settings. Its methods are REST only: the
bridge transport rejects them with `NotSupportedError`. NAMS decides which
credential may call each one, and refuses another with 403
(`ForbiddenError`):

| Credential | Methods |
|---|---|
| Any | `list`, `listMyInvitations`, `getResolutionConfig`, `getRelationsConfig` |
| A user token, an Admin API key or a Lifecycle API key | `create` |
| A user token or an Admin API key | `get`, `listArchives`, `listMembers`, `getDatabase` |
| As above, a Workspace API key created with `allowProvision`, or the Lifecycle API key that created the workspace | `provision`, `reprovision` |
| A user token, the API key that created the workspace, or an Admin API key when no key is on record as its creator | `delete` |
| A user token | every other method |

On a workspace, the caller must also be an owner or admin, or an owner to
`delete` it; reading the resolution and relations settings needs only
membership.

NAMS records which API key created a workspace, and a key rotated from it
counts as the same key. An Admin API key provisions every workspace that its
user administers, but does not delete one that another key created. No key is on
record for a workspace that a user made, that NAMS made at sign-in, or that is
older than the record. A Lifecycle API key reads no memory, so `connect()`
rejects with `ForbiddenError`: call the methods without it.

`create` takes `deleteAfterMinutes`, a whole number from 5 to 1440, for a
temporary workspace; another value throws `ValidationError` before any request.
`create`, `get` and `list` return the deadline as `deleteAt`. Once it has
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

NAMS 2.5.0, as released, and earlier releases ignore `deleteAfterMinutes`, so
the workspace lives until you delete it and comes back without `deleteAt`. They
have no Lifecycle API keys, and `delete` needs a user token there.

A user token is an access token of the deployment's identity provider, as the
console sends it, or a NAMS access token that `auth.refreshAccessToken`
returns. Pass it as `apiKey`, or return it from `tokenProvider` to replace it
when it expires. Name the workspace of an identity-provider token with
`workspaceId`; a NAMS access token acts on the workspace that it was issued
for. The SDK has no sign-in flow.

`switchDatabase("managed")` can return before the managed database serves: its
result then has `retry` and `status: "provisioning"`. The workspace is already
managed; call `provision` to continue, not `switchDatabase` again.

`revealDatabaseCredentials` returns the database password. The client logs no
request or response body, and an error carries only NAMS's error body: keep
the result out of your logs too.

### API keys

`client.auth` manages the caller's API keys, on REST only. NAMS decides which
credential may call each method, and refuses another with 403
(`ForbiddenError`):

| Credential | Methods |
|---|---|
| A user token or an Admin API key | `listApiKeys`, `revokeApiKey` |
| A user token, or an API key that does not expire before the new key: an Admin API key, or a Lifecycle API key for a workspace that it created | `createApiKey` |
| A user token, or an Admin API key for itself only | `revealApiKey` |
| A user token | `rotateApiKey` |

No API key can rotate a key, itself included, and revealing another key needs a
user token. A Workspace API key, a Lifecycle API key and an MCP OAuth token can
reveal and rotate no key. The user token is the one that [workspace
administration](#workspace-administration) needs; the NAMS console manages the
same keys.

`createApiKey` takes a category: `workspace`, `admin` or `lifecycle`. A
Lifecycle API key creates, provisions and deletes workspaces, and creates
Workspace API keys for those that it created, but reads and writes no memory.
Only a user token or an Admin API key can create one. Each workspace that a
Lifecycle API key creates needs [a deadline](#workspace-administration).

A new key lives 90 days, or `expiresInMinutes`, a whole number from 5 to 1440;
another value throws `ValidationError` before any request. `createApiKey` and
`rotateApiKey` return the key's `expiresAt`, and a rotated key gets the
lifetime of the key that it replaces, from the start. An API key cannot create
a key that expires after it does, so an Admin or Lifecycle API key that expires
passes an `expiresInMinutes` that ends sooner: NAMS answers a longer one, or
none, with 400 `invalid_expires_in_minutes` (`BadRequestError`).

NAMS 2.5.0, as released, and earlier releases support neither: they ignore
`expiresInMinutes`, so the key lives 90 days and comes back without
`expiresAt`, and they answer the category `lifecycle` with 400.

### Errors and retries

A failed REST call rejects with a type for its status. Each one has
`statusCode`, `responseBody` (the parsed body), and, apart from the auth
errors, `code` (the NAMS error code, such as `database_busy`) and
`retryAfter` (seconds from a `Retry-After` header given in seconds; an HTTP
date is ignored).

| Status | Type | Extends |
| --- | --- | --- |
| 400 | `BadRequestError` | `TransportError` |
| 400 `invalid_limit` | `InvalidLimitError`, with the service's `max` | `BadRequestError` |
| 401 | `AuthenticationError` | `MemoryError` |
| 403 | `ForbiddenError` | `AuthenticationError` |
| 409 | `ConflictError` | `TransportError` |
| 422 | `UnprocessableEntityError` | `TransportError` |
| 424 | `ExternalDatabaseError` | `TransportError` |
| 429 | `RateLimitError` | `TransportError` |
| 503 | `ServiceUnavailableError` | `TransportError` |
| other | `TransportError` | `MemoryError` |

A write whose type the active ontology does not declare, or that lacks a
property the ontology requires, rejects with `UnprocessableEntityError` and
the code `schema_violation`; `responseBody` holds the rest of what NAMS
reports, such as `declared_types`.

Its message reads `<method> failed: HTTP <status>: <code>: <text>`, for
example `list_conversations failed: HTTP 409: database_busy: the workspace
database is busy`; the code and text are left out when the body has neither.
`ValidationError` is the SDK's own check before a request is sent.

The REST transport sends a request again, at most `maxRetries` times, in two
cases:

- NAMS refused it before acting and said when to try again: 409
  `database_busy`, 429 `rate_limited`, or 503 `writes_paused` or
  `user_partition_not_ready`, each with `Retry-After`. The client waits that
  long, unless it is longer than
  `maxRetryWait`; then the call fails at once with `retryAfter` set. This
  applies to every method, POST included.
- A GET, PUT or DELETE timed out or lost its connection. The client waits
  0.5 s, then 1 s. A POST is not sent again, because NAMS may have acted on
  it. After the last try, a timeout rejects with the `TimeoutError` from
  `fetch` and a lost connection with `ConnectionError`.

Nothing else is retried: not a 429 with another code, not a 5xx, and not a
refusal without `Retry-After`, whatever the method. The bridge transport
never retries.

## 🤝 Contributing

We welcome contributions. See
[Contributing](https://github.com/neo4j-labs/project-nams-integrations#contributing)
in the repository's README for the commit hooks, and
[`docs/maintaining.md`](https://github.com/neo4j-labs/project-nams-integrations/blob/main/docs/maintaining.md)
for how the repository is maintained.

This package lives with the NAMS SDKs for Python, Go, C#, R and Java in
[`neo4j-labs/project-nams-integrations`](https://github.com/neo4j-labs/project-nams-integrations).
They implement the same memory model against the same backend (NAMS). The
cross-language behavioral contract is defined and certified by the
[`agent-memory-tck`](https://github.com/neo4j-labs/agent-memory-tck) spec
repo. The Python SDK is `neo4j-nams`, distinct from
[`neo4j-agent-memory`](https://pypi.org/project/neo4j-agent-memory/), the
Python package of
[`neo4j-labs/agent-memory`](https://github.com/neo4j-labs/agent-memory).

## 💬 Support

- [Neo4j Community Forum](https://community.neo4j.com) — questions and
  discussion (primary)
- [GitHub Issues](https://github.com/neo4j-labs/project-nams-integrations/issues) —
  bug reports and feature requests
- Security vulnerabilities: see Neo4j's
  [Responsible Disclosure Policy](https://neo4j.com/trust-center/responsible-disclosure/)

## 📝 License

Apache-2.0 — see [LICENSE](https://github.com/neo4j-labs/project-nams-integrations/blob/main/sdks/typescript/LICENSE).
