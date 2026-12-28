# Neo4j.Nams — C# Client

[![.NET 8](https://img.shields.io/badge/.NET-8.0+-512bd4.svg?logo=dotnet)](https://dotnet.microsoft.com/)
[![License](https://img.shields.io/badge/License-Apache_2.0-blue.svg)](https://github.com/neo4j-labs/project-nams-integrations/blob/main/LICENSE)

C# client for the [Neo4j Agent Memory Service (NAMS)](https://memory.neo4jlabs.com): short-term, long-term, and reasoning memory for AI agents backed by Neo4j.

## Installation

```bash
dotnet add package Neo4j.Nams
```

## Quick Start

```csharp
using Neo4j.Nams;
using Neo4j.Nams.Models;

await using var client = new MemoryClient(new MemoryClientOptions
{
    Endpoint = "https://memory.neo4jlabs.com/v1",
    ApiKey = "nams_..."
});
await client.ConnectAsync();

// Short-term memory
var conversation = await client.ShortTerm.CreateConversationAsync("alice");
await client.ShortTerm.AddMessageAsync(conversation.Id, MessageRole.User, "Hello!");
var history = await client.ShortTerm.GetConversationAsync(conversation.Id);

// Long-term memory
var alice = await client.LongTerm.AddEntityAsync("Alice Johnson", "person", description: "Engineer");
var acme = await client.LongTerm.AddEntityAsync("Acme Corp", "organization");
await client.LongTerm.AddRelationshipAsync(alice.Id, acme.Id, "WORKS_AT");

// Reasoning memory
var trace = await client.Reasoning.StartTraceAsync(conversation.Id, "Research task");
var step = await client.Reasoning.AddStepAsync(trace.Id, thought: "Analyzing data", action: "search");
await client.Reasoning.CompleteTraceAsync(trace.Id, outcome: "Found results", success: true);
```

## Architecture

The client mirrors the TypeScript and Go implementations:

```
MemoryClient
├── ShortTerm   — CreateConversation, AddMessage, BulkAddMessages, GetConversation, GetContext, GetObservations, GetReflections, SearchMessages, ListConversations, GetConversationMetadata, GetExtractionStatus, DeleteConversation, ListSessions, ClearSession, DeleteMessage*
├── LongTerm    — AddEntity, BulkAddEntities, SearchEntities, GetEntityByName, ListEntities, CountEntities, GetEntity, UpdateEntity, DeleteEntity, SetEntityFeedback, GetEntityHistory, MergeEntities, MergeDuplicateEntities, AddRelationship, BulkAddRelationships, GetRelatedEntities, GetEntityGraph, ExpandGraph, AddPreference*, SearchPreferences*, AddFact*
├── Reasoning   — StartTrace, AddStep, RecordToolCall, CompleteTrace, GetTraceWithSteps, ListTraces, GetToolStats, GetSimilarTraces, SearchSteps, LinkTraceToMessage, RecordStep, ListSteps, ExplainStep, GetTraceByConversation, GetEntityProvenance
├── Query       — Cypher
├── Auth        — ListApiKeys, CreateApiKey, RevokeApiKey, RotateApiKey, RevealApiKey, RefreshAccessToken
├── Ontology    — List, Get, GetVersion, GetActive, CloneTemplate, Create, Update, Activate, Delete, ImportDocument, Diff, Migrate, GetMigration, ListPendingTypes, MapPendingType
├── Reviews     — List, GetStats, Decide, Reopen
├── Skills      — GetCapabilities, Generate, GetRun, List, Get, Review, Publish, Delete, ListPublished, Download, Verify, ExplainProvenance, GetDrift, GetGovernance, PreviewEdit, CommitEdit, ExtractSubprocedure
└── Workspace   — Create, List, Get, Rename, Delete, Provision, Reprovision, ListArchives, ListMembers, InviteMember, RemoveMember, ListInvitations, RevokeInvitation, ListMyInvitations, AcceptInvitation, DeclineInvitation, Leave, GetDatabase, SwitchDatabase, TestDatabaseConnection, RevealDatabaseCredentials, GetResolutionConfig, SetResolutionConfig, GetRelationsConfig, SetRelationsConfig
```

NAMS has no route for the methods marked `*`: on the REST transport, which the
quick start uses, each throws `NotSupportedException`, and only the bridge
transport has them. To store a fact in NAMS, relate two entities with
`AddRelationshipAsync`.

`Ontology` manages the ontologies that extraction validates against, on REST
only: on the bridge transport each method throws `NotSupportedException`.
`ListPendingTypesAsync()` lists the types that extraction met and the active
version did not declare, and `ListPendingTypesAsync(ontologyId)` those of every
version of one ontology; a blank `ontologyId` throws `ValidationException`
before any request. `MapPendingTypeAsync(ontologyId, pendingTypeId,
target)` makes one an extraction alias of a declared type, in a new revision
that `ActivateAsync` binds.

`Reviews` works the entity-resolution review queue, the pairs of entities
that NAMS's resolver found alike but did not merge, on REST only: on the
bridge transport each method throws `NotSupportedException`. `DecideAsync`
and `ReopenAsync` take the pair's source and target, as `ListAsync` returns
them, or as `BulkAddEntitiesAsync` reports an entity that NAMS queued for
review (its `Id` and `DuplicateOf`), and compute its pairId as NAMS does.

`Skills` is REST only: on the bridge transport each method throws
`NotSupportedException`. Each result has the properties that the pinned spec
declares for its response, and `DownloadAsync` returns the skill package's zip
bytes.

All methods are `async Task<T>` with optional `CancellationToken`. The client implements `IAsyncDisposable` for deterministic cleanup.

### Workspace

A workspace API key is bound to its workspace and needs no `WorkspaceId`;
NAMS refuses another one with 403. An account-wide (admin) key names the
workspace that it acts on with `MemoryClientOptions.WorkspaceId`, or the
`MEMORY_WORKSPACE_ID` environment variable when the option is null. The REST
transport sends it as the `X-Workspace-Id` header on every request but those
that act on the account: `client.Auth`, and the `client.Workspace` methods
`CreateAsync`, `ListAsync`, `ListMyInvitationsAsync`, `AcceptInvitationAsync`,
`DeclineInvitationAsync` and `LeaveAsync`. Without one, NAMS refuses an admin
key's workspace calls with 400 `workspace_id required`, and `ConnectAsync`
throws `BadRequestException`. One client acts on one workspace; the bridge
transport sends none. An `X-Workspace-Id` in `Headers` wins, and goes on every
request.

### Workspace administration

`client.Workspace` creates and provisions workspaces, and manages their
members, invitations, database and settings. Its methods are REST only: the
bridge transport throws `NotSupportedException`. NAMS decides which credential
may call each one, and refuses another with 403 (`ForbiddenException`):

| Credential | Methods |
|---|---|
| Any | `ListAsync`, `ListMyInvitationsAsync`, `GetResolutionConfigAsync`, `GetRelationsConfigAsync` |
| A user token, an Admin API key or a Lifecycle API key | `CreateAsync` |
| A user token or an Admin API key | `GetAsync`, `ListArchivesAsync`, `ListMembersAsync`, `GetDatabaseAsync` |
| As above, a Workspace API key created with `allowProvision`, or the Lifecycle API key that created the workspace | `ProvisionAsync`, `ReprovisionAsync` |
| A user token, the API key that created the workspace, or an Admin API key when no key is on record as its creator | `DeleteAsync` |
| A user token | every other method |

On a workspace, the caller must also be an owner or admin, or an owner to
`DeleteAsync` it; reading the resolution and relations settings needs only
membership. A set sends only the properties that are not null, and NAMS gives
the others its defaults, not their stored values.

NAMS records which API key created a workspace, and a key rotated from it
counts as the same key. An Admin API key provisions every workspace that its
user administers, but does not delete one that another key created. No key is on
record for a workspace that a user made, that NAMS made at sign-in, or that is
older than the record. A Lifecycle API key reads no memory, so `ConnectAsync`
throws `ForbiddenException`: call the methods without it.

`CreateAsync` takes `deleteAfterMinutes`, a whole number from 5 to 1440, for a
temporary workspace; another value throws `ValidationException` before any
request. `CreateAsync`, `GetAsync` and `ListAsync` return the deadline as
`DeleteAt`. Once it has passed, NAMS deletes the workspace in any status, with
its database and no snapshot, and revokes its API keys. NAMS looks for such
workspaces about once an hour, so one can live longer. A switch to an external
database removes the deadline.

A Lifecycle API key must send a deadline: without one NAMS answers 400
`invalid_delete_after_minutes` (`BadRequestException`). A self-hosted NAMS
answers a deadline with 409 `managed_provisioning_disabled`
(`ConflictException`), so a Lifecycle API key creates no workspace there. A
deleted workspace keeps its name, and NAMS answers 409 `name_taken` when its
owner uses that name again: give each temporary workspace a name of its own.

NAMS 2.5.0, as released, and earlier releases ignore `deleteAfterMinutes`, so
the workspace lives until you delete it and comes back without `DeleteAt`. They
have no Lifecycle API keys, and `DeleteAsync` needs a user token there.

A user token is an access token of the deployment's identity provider, as the
console sends it, or a NAMS access token that `Auth.RefreshAccessTokenAsync`
returns. Pass it as `MemoryClientOptions.ApiKey`, or return it from
`MemoryClientOptions.TokenProvider` to replace it when it expires. Name the
workspace of an identity-provider token with `WorkspaceId`; a NAMS access
token acts on the workspace that it was issued for. The SDK has no sign-in
flow.

`RevealDatabaseCredentialsAsync` returns the database password. The client
logs no request or response body, and an exception carries only NAMS's error
body: keep the result out of your logs too.

### API keys

`client.Auth` manages the caller's API keys, on REST only. NAMS decides which
credential may call each method, and refuses another with 403
(`ForbiddenException`):

| Credential | Methods |
|---|---|
| A user token or an Admin API key | `ListApiKeysAsync`, `RevokeApiKeyAsync` |
| A user token, or an API key that does not expire before the new key: an Admin API key, or a Lifecycle API key for a workspace that it created | `CreateApiKeyAsync` |
| A user token, or an Admin API key for itself only | `RevealApiKeyAsync` |
| A user token | `RotateApiKeyAsync` |

No API key can rotate a key, itself included, and revealing another key needs a
user token. A Workspace API key, a Lifecycle API key and an MCP OAuth token can
reveal and rotate no key. The user token is the one that [workspace
administration](#workspace-administration) needs; the NAMS console manages the
same keys.

`CreateApiKeyAsync` takes a category: `Workspace`, `Admin` or `Lifecycle`. A
Lifecycle API key creates, provisions and deletes workspaces, and creates
Workspace API keys for those that it created, but reads and writes no memory.
Only a user token or an Admin API key can create one. Each workspace that a
Lifecycle API key creates needs [a deadline](#workspace-administration).

A new key lives 90 days, or `expiresInMinutes`, a whole number from 5 to 1440;
another value throws `ValidationException` before any request.
`CreateApiKeyAsync` and `RotateApiKeyAsync` return the key's `ExpiresAt`, and a
rotated key gets the lifetime of the key that it replaces, from the start. An
API key cannot create a key that expires after it does, so an Admin or Lifecycle
API key that expires passes an `expiresInMinutes` that ends sooner: NAMS answers
a longer one, or none, with 400 `invalid_expires_in_minutes`
(`BadRequestException`).

NAMS 2.5.0, as released, and earlier releases support neither: they ignore
`expiresInMinutes`, so the key lives 90 days and comes back without
`ExpiresAt`, and they answer the category `Lifecycle` with 400.

### Deleting all memory

`await client.ClearAllDataAsync()` deletes the memory of the whole workspace,
for every user: conversations and their messages, reasoning traces, steps and
tool calls, entities with their aliases, relationships and feedback, and
skills. It asks for no confirmation. The ontology, settings, members and API
keys stay. The key needs the `memory:write` and `entities:write` scopes. NAMS
deletes in batches, and the client sends `DELETE /v1/memory/all` again until
NAMS answers `deleted`. Each round can take up to about a minute, so its
request times out after 60 seconds, or after `MemoryClientOptions.Timeout` when
that is longer.

### Per-user memory

On REST, every method whose NAMS operation takes a user has a `userId`
parameter. A read with a user returns only that user's memory, so shared
entities are left out; a read without one returns every user's memory and the
shared one. `Entity.UserId` is the user whose memory holds the entity, and
null on a shared one. A create with a user puts the entity in that user's
memory, and without one shares it. `userId` scopes data for a trusted backend;
it is not access control. A blank `userId` throws `ValidationException`, and
on the bridge transport any `userId` but `CreateConversationAsync`'s throws
`NotSupportedException`.

```csharp
await client.LongTerm.AddEntityAsync("Acme", "organization", userId: "alice");
var mine = await client.LongTerm.SearchEntitiesAsync("Acme", userId: "alice");
```

`await client.DeleteUserMemoryAsync("alice")` deletes everything stored for
one user: the conversations created with that `userId`, with everything they
own, and the entities in that user's memory, with their aliases and
relationships. Shared entities and other users' memory stay. NAMS deletes in
batches, and the client sends `DELETE /v1/memory` again until NAMS answers
`deleted`; the result counts what every call deleted.

## Errors and retries

A failed REST call throws a `TransportException` subclass, an
`AuthenticationException` for a 401 or 403, or a `NotFoundException` for a
404. `TransportException` and `AuthenticationException` carry `StatusCode` and
`ResponseBody`. A `TransportException` also carries `Code`, the NAMS error code
such as `database_busy`, and `RetryAfter`, the `Retry-After` header when given
in seconds (null when there is none, or when it is an HTTP date). Each
message, the 404's included, reads `<method> failed: HTTP <status>: <code>:
<text>`, leaving out the code and text when the body has neither.

| Status | Throws |
| --- | --- |
| 400 | `BadRequestException` |
| 400 `invalid_limit` | `InvalidLimitException`, a `BadRequestException` with `Max`, the largest limit the service accepts |
| 401 | `AuthenticationException` |
| 403 | `ForbiddenException`, an `AuthenticationException` |
| 404 | `NotFoundException` |
| 409 | `ConflictException` |
| 422 | `UnprocessableEntityException` |
| 424 | `ExternalDatabaseException` |
| 429 | `RateLimitException` |
| 503 | `ServiceUnavailableException` |
| other | `TransportException` |

A write whose type the active ontology does not declare, or that lacks a
property the ontology requires, throws `UnprocessableEntityException` with the
`Code` `schema_violation`; `ResponseBody` holds the rest of what NAMS reports,
such as `declared_types`.

The REST transport sends a request again, at most `MaxRetries` times (default
2, `MaxRetries = 0` turns it off), in two cases:

- NAMS refused it before acting and said when to try again: 409
  `database_busy`, 429 `rate_limited`, or 503 `writes_paused` or
  `user_partition_not_ready`, each with `Retry-After`. The client waits that
  long, unless it is longer than `MaxRetryWait` (default 120 seconds); then the
  call throws at once with `RetryAfter` set. This applies to every method,
  POST included.
- A GET, PUT or DELETE timed out or lost its connection. The client waits
  0.5s, then 1s. A POST is not sent again, because NAMS may have acted on it.

Nothing else is retried: not a 429 with another code, not a 5xx, and not a
refusal without `Retry-After`, whatever the method. Cancelling the call's
`CancellationToken` stops a request in flight and the wait before a retry. The
bridge transport never retries.

```csharp
await using var client = new MemoryClient(new MemoryClientOptions
{
    Endpoint = "https://memory.neo4jlabs.com/v1",
    ApiKey = "nams_...",
    MaxRetries = 2,
    MaxRetryWait = TimeSpan.FromSeconds(120),
});
```

## Building

```bash
dotnet build Neo4j.Nams.sln
dotnet test tests/Neo4j.Nams.Tests/
```

## Conformance Testing

The conformance server enables the Python TCK to validate this C# implementation via the HTTP bridge protocol:

```bash
# Terminal 1: Start the conformance server (proxies to upstream memory service)
MEMORY_ENDPOINT=http://localhost:7474 dotnet run --project conformance/Neo4j.Nams.Conformance

# Terminal 2: Run the TCK against it
cd ../..
uv run pytest -m "bronze or silver or gold" --bridge-url http://localhost:3001 -v
```

## Project Structure

```
sdks/csharp/
├── src/Neo4j.Nams/                  # Core library
│   ├── MemoryClient.cs              # Root client composing sub-clients
│   ├── Transport/                   # ITransport + HttpTransport
│   ├── ShortTerm/                   # Short-term memory operations
│   ├── LongTerm/                    # Long-term memory operations
│   ├── Reasoning/                   # Reasoning memory operations
│   ├── Ontologies/                  # Ontology operations
│   ├── Reviews/                     # Entity-resolution review queue
│   ├── Skills/                      # Skills distilled from memory
│   ├── Workspaces/                  # Workspace administration
│   ├── Models/                      # Data models (Message, Entity, etc.)
│   └── Errors/                      # Exception hierarchy
├── conformance/                     # TCK bridge conformance server
├── tests/                           # xUnit tests
└── Neo4j.Nams.sln
```
