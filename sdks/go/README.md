# Go Client — nams

[![neo4j-labs](https://img.shields.io/badge/Neo4j_Labs-Experimental-orange?logo=neo4j)](https://neo4j.com/labs/)
[![TCK Gold](https://img.shields.io/badge/agent--memory--tck-Gold-D4AF37?logo=neo4j)](https://github.com/neo4j-labs/agent-memory-tck)

Go client for the [Neo4j Agent Memory Service (NAMS)](https://memory.neo4jlabs.com): a shared memory layer for AI agents backed by Neo4j.

> **Neo4j Labs Project** — This is an experimental project under active development. APIs may change without notice.

## Installation

```bash
go get github.com/neo4j-labs/project-nams-integrations/sdks/go/nams
```

## Quick Start

```go
package main

import (
	"context"
	"fmt"
	"log"

	"github.com/neo4j-labs/project-nams-integrations/sdks/go/nams"
)

func main() {
	if err := run(context.Background()); err != nil {
		log.Fatal(err)
	}
}

func run(ctx context.Context) error {
	client, err := nams.New(
		nams.WithEndpoint("https://memory.neo4jlabs.com/v1"),
		nams.WithAPIKey("your-api-key"),
	)
	if err != nil {
		return err
	}
	defer client.Close(ctx)

	if err := client.Connect(ctx); err != nil {
		return err
	}

	// Short-term memory
	conv, err := client.ShortTerm.CreateConversation(ctx, nams.CreateConversationParams{UserID: "alice"})
	if err != nil {
		return err
	}
	if _, err := client.ShortTerm.AddMessage(ctx, conv.ID, nams.RoleUser, "Hello!"); err != nil {
		return err
	}
	history, err := client.ShortTerm.GetConversation(ctx, conv.ID)
	if err != nil {
		return err
	}
	fmt.Println("Messages:", len(history.Messages))

	// Long-term memory
	entity, err := client.LongTerm.AddEntity(ctx, "Alice Johnson", "person",
		nams.WithDescription("Software engineer"),
	)
	if err != nil {
		return err
	}
	fmt.Println("Entity:", entity.Name)

	// Reasoning memory
	trace, err := client.Reasoning.StartTrace(ctx, conv.ID, "Research task")
	if err != nil {
		return err
	}
	step, err := client.Reasoning.AddStep(ctx, trace.ID,
		nams.WithThought("Search for Alice"),
		nams.WithAction("search_entities"),
	)
	if err != nil {
		return err
	}
	if _, err := client.Reasoning.RecordToolCall(ctx, step.ID, "search_entities",
		map[string]any{"query": "Alice"},
		nams.WithDurationMs(150),
	); err != nil {
		return err
	}
	_, err = client.Reasoning.CompleteTrace(ctx, trace.ID,
		nams.WithOutcome("Found Alice"),
		nams.WithSuccess(true),
	)
	return err
}
```

## MCP

Agents that speak MCP connect to the hosted NAMS MCP server at
`https://memory.neo4jlabs.com/mcp`.

## Workspace

A workspace API key is bound to its workspace and needs no workspace option;
NAMS refuses another one with 403. An account-wide (admin) key names the
workspace that it acts on with `nams.WithWorkspaceID`, or the
`MEMORY_WORKSPACE_ID` environment variable without the option. The REST
transport sends it as the `X-Workspace-Id` header on every request but those
that act on the account: `Client.Auth`, and the `Client.Workspace` methods
`Create`, `List`, `ListMyInvitations`, `AcceptInvitation`, `DeclineInvitation`
and `Leave`. Without one, NAMS refuses an admin
key's workspace calls with 400 `workspace_id required`, and `Connect` returns
a `*nams.TransportError` that matches `ErrBadRequest`. One client acts on one
workspace; the bridge transport sends none. An `X-Workspace-Id` set with
`WithHeaders` wins, and goes on every request.

## Errors and retries

A failed REST call returns a `*nams.TransportError`, or a
`*nams.AuthenticationError` for a 401 or 403. Both carry `StatusCode` and
`Body`, the parsed response. A `TransportError` also carries `Code`, the NAMS
error code such as `database_busy`; `RetryAfter`, a `*time.Duration` from a
`Retry-After` header given in seconds (nil when there is none, or when it is
an HTTP date); and `Max`, the largest limit the service accepts, for
`invalid_limit`. The message reads `<method> failed: HTTP <status>: <code>:
<text>`, leaving out the code and text when the body has neither. Tell the
kinds apart with `errors.Is`:

| Status | Matches |
| --- | --- |
| 400 | `ErrBadRequest` |
| 400 `invalid_limit` | `ErrInvalidLimit` and `ErrBadRequest` |
| 403 | `ErrForbidden`, on an `*AuthenticationError` |
| 409 | `ErrConflict` |
| 422 | `ErrUnprocessableEntity` |
| 424 | `ErrExternalDatabase` |
| 429 | `ErrRateLimited` |
| 503 | `ErrServiceUnavailable` |

A write whose type the active ontology does not declare, or that lacks a
property the ontology requires, matches `ErrUnprocessableEntity` with the
`Code` `schema_violation`; `Body` holds the rest of what NAMS reports, such
as `declared_types`.

```go
var te *nams.TransportError
if errors.Is(err, nams.ErrConflict) && errors.As(err, &te) && te.Code == "database_unavailable" {
    // the workspace database is down; retrying soon will not help
}
```

The REST transport sends a request again, at most `MaxRetries` times
(default 2, `nams.WithMaxRetries(0)` turns it off), in two cases:

- NAMS refused it before acting and said when to try again: 409
  `database_busy`, 429 `rate_limited`, or 503 `writes_paused` or
  `user_partition_not_ready`, each with `Retry-After`. The client waits that
  long, unless it is longer than `MaxRetryWait` (default 120s, set with
  `nams.WithMaxRetryWait`); then the call fails at once with `RetryAfter`
  set. This applies to every method, POST included.
- A GET, PUT or DELETE timed out or lost its connection. The client waits
  0.5s, then 1s. A POST is not sent again, because NAMS may have acted on it.

Nothing else is retried: not a 429 with another code, not a 5xx, and not a
refusal without `Retry-After`, whatever the method. Cancelling the call's
context stops a request in flight and the wait before a retry. The bridge
transport never retries.

## API Reference

### Client

| Method | Description |
|--------|-------------|
| `New(opts...)` | Create a new client |
| `Connect(ctx)` | Validate connection |
| `Close(ctx)` | Release resources |
| `ClearAllData(ctx)` | Delete all memory of the whole workspace, for every user (see below) |
| `DeleteUserMemory(ctx, userID)` | Delete one user's memory, and count what was deleted (see below) |

`ClearAllData` deletes the conversations and their messages, reasoning traces,
steps and tool calls, entities with their aliases, relationships and feedback,
and skills of the whole workspace. It asks for no confirmation. The ontology,
settings, members and API keys stay. The key needs the `memory:write` and
`entities:write` scopes. NAMS deletes in batches, and the client sends
`DELETE /v1/memory/all` again until NAMS answers `deleted`. Each round can take
up to about a minute, so its request times out after 60 seconds, or after the
`WithTimeout` timeout when that is longer.

`DeleteUserMemory` deletes everything stored for one user: the conversations
created with that user, with everything they own, and the entities in that
user's memory, with their aliases and relationships. Shared entities and other
users' memory stay. NAMS deletes in batches, and the client sends
`DELETE /v1/memory` again until NAMS answers `deleted`; the result counts what
every call deleted.

### Per-user memory

On REST, every method whose NAMS operation takes a user accepts
`WithUserID(userID)`. A read with a user returns only that user's memory, so
shared entities are left out; a read without one returns every user's memory
and the shared one. `Entity.UserID` is the user whose memory holds the entity,
and empty on a shared one. A create with a user puts the entity in that user's
memory, and without one shares it. The user scopes data for a trusted backend;
it is not access control. A blank user fails with `*ValidationError`, and on
the bridge transport any user but `CreateConversation`'s fails with
`*NotSupportedError`.

```go
_, err := c.LongTerm.AddEntity(ctx, "Acme", "organization", nams.WithUserID("alice"))
mine, err := c.LongTerm.SearchEntities(ctx, "Acme", 10, nams.WithUserID("alice"))
```

### Bridge-only methods

NAMS has no route for `AddPreference`, `AddFact`, `SearchPreferences` and
`DeleteMessage`, marked "bridge only" below: on the REST transport, which the
quick start uses, each returns a `*NotSupportedError`. To store a fact in NAMS,
relate two entities with `AddRelationship`.

### ShortTerm

On REST a session is a conversation: its ID is the one that
`CreateConversation` returns.

| Method | Description |
|--------|-------------|
| `CreateConversation(ctx, params)` | Create a conversation for `params.UserID`, with optional `Metadata`; NAMS assigns its `ID` |
| `AddMessage(ctx, sessionID, role, content, opts...)` | Add message; `WithMetadata` stores string values with it |
| `BulkAddMessages(ctx, conversationID, messages)` | Add up to 100 messages in one request |
| `GetConversation(ctx, sessionID, opts...)` | Get conversation; `WithLimit` sets how many messages |
| `GetContext(ctx, conversationID)` | The conversation's reflections, observations and recent messages |
| `GetObservations(ctx, conversationID, limit)` | The observations that NAMS wrote about the conversation |
| `GetReflections(ctx, conversationID)` | The reflections that NAMS wrote about the conversation |
| `SearchMessages(ctx, query, opts...)` | Search messages, of every conversation or, with `WithSessionID`, of one |
| `ListConversations(ctx, limit, opts...)` | One `*ConversationPage`, newest first, with the `NextCursor` that `WithCursor` reads (REST only); `WithUserID` keeps one user's |
| `GetConversationMetadata(ctx, conversationID)` | A conversation without its messages |
| `GetExtractionStatus(ctx, conversationID)` | Where entity extraction stands for each message (REST only) |
| `DeleteConversation(ctx, conversationID, opts...)` | Delete a conversation and its messages; `WithPurge` also removes what NAMS extracted from it (REST only) |
| `ListSessions(ctx, opts...)` | List sessions |
| `ClearSession(ctx, sessionID)` | Clear session; on REST, delete the conversation |
| `DeleteMessage(ctx, messageID)` | Delete message (bridge only) |

### LongTerm

| Method | Description |
|--------|-------------|
| `AddEntity(ctx, name, entityType, opts...)` | Create entity; after a merge, the existing entity with `Resolution` set; `WithDescription`, `WithEntityProperties` (REST only) and `WithUserID` |
| `BulkAddEntities(ctx, entities)` | Create up to 100 entities in one request, with one outcome per entity, a failed one included (REST only) |
| `AddPreference(ctx, category, preference, opts...)` | Store preference (bridge only) |
| `SearchPreferences(ctx, query, opts...)` | Search preferences (bridge only) |
| `AddFact(ctx, subject, predicate, obj)` | Store fact (bridge only) |
| `SearchEntities(ctx, query, limit, opts...)` | Search entities; `WithEntityType` keeps the matches of one type (REST only) |
| `GetEntityByName(ctx, name, opts...)` | Best match for a name, or nil; `WithEntityType` keeps the matches of one type |
| `GetRelatedEntities(ctx, entityID, opts...)` | The entities that relationships reach, nearest first with their `Hops`, and `Truncated`; `WithRelType`, `WithDepth` (1 to 3), `WithRelatedLimit` (REST only) and `WithUserID` |
| `AddRelationship(ctx, sourceID, targetID, relType, opts...)` | Relate two entities; `WithConfidence` sets its confidence (REST only) |
| `BulkAddRelationships(ctx, relationships)` | Create up to 100 relationships in one request, with one outcome per relationship, a failed one included (REST only) |
| `ListEntities(ctx, entityType, limit, opts...)` | One `*EntityPage` of entities, with the `NextCursor` that `WithCursor` reads; `WithEntitySort`, `WithSortOrder`, `WithFrom`, `WithTo` (REST only) and `WithUserID` |
| `GetEntity(ctx, entityID, opts...)` | One entity with its relationships; `WithUserID` |
| `UpdateEntity(ctx, entityID, params)` | Change an entity's `Name` or `Description`, and return it |
| `DeleteEntity(ctx, entityID)` | Delete an entity |
| `SetEntityFeedback(ctx, entityID, userScore, confirmed)` | Score an entity from 0 to 1, and mark it confirmed |
| `GetEntityHistory(ctx, entityID, opts...)` | The mentions of an entity across conversations; `WithUserID` |
| `CountEntities(ctx, opts...)` | The number of entities, leaving out those merged into another; `WithUserID` (REST only) |
| `GetEntityGraph(ctx, opts...)` | The entities and the relationships among them, with the `Truncated` that NAMS sends; `WithGraphLimit`, `WithEntityType`, `WithFrom`, `WithTo` (REST only) and `WithUserID` |
| `ExpandGraph(ctx, nodeID, loadedIDs, opts...)` | A node's new neighbours of any memory label and the relationships among them, with `Truncated`, `Total` and `Shown`; `WithDepth` (1 to 3) and `WithUserID` (REST only) |
| `MergeDuplicateEntities(ctx, sourceID, targetID, opts...)` | Merge a duplicate and return the entity that remains; `WithCanonicalName` names it |
| `MergeEntities(ctx, sourceID, targetID)` | Merge an entity into another and return the merge's result |

### Reasoning

| Method | Description |
|--------|-------------|
| `StartTrace(ctx, sessionID, task, opts...)` | Start trace; on REST, `WithTraceMetadata` and `WithTriggeredByMessageID` |
| `AddStep(ctx, traceID, opts...)` | Add the next step; on REST, `WithThought` and `WithAction` are required |
| `RecordToolCall(ctx, stepID, toolName, args, opts...)` | Record tool call |
| `CompleteTrace(ctx, traceID, opts...)` | Complete trace |
| `GetTraceWithSteps(ctx, traceID)` | The trace with its steps and their tool calls, or nil when there is none |
| `ListTraces(ctx, opts...)` | One page of traces, each with its steps and their tool calls; `WithTracesOffset` reads a later page, and `WithUserID` keeps one user's |
| `GetToolStats(ctx, toolName)` | Call counters per tool, most-called first; `""` for every tool |
| `GetSimilarTraces(ctx, in, opts...)` | Traces whose task is like `in.Task`, each with its steps; a `Limit` of 0 asks for 5 |
| `SearchSteps(ctx, in, opts...)` | Steps like `in.Query`, each with its score and its trace's task, outcome and success; `WithUserID` keeps one user's; REST only |
| `LinkTraceToMessage(ctx, traceID, messageID)` | Record the message that started a trace; REST only |
| `RecordStep(ctx, in)` | Record a step under `in.ConversationID`; `in.TraceID` makes it the next step of that trace (REST only) |
| `ListSteps(ctx, conversationID)` | The steps of a conversation |
| `ExplainStep(ctx, stepID)` | A step with its tool calls and the entities it influenced |
| `GetTraceByConversation(ctx, conversationID)` | The reasoning trace of a conversation |
| `GetEntityProvenance(ctx, entityID)` | The reasoning that influenced an entity |

### Query

| Method | Description |
|--------|-------------|
| `Cypher(ctx, in)` | Run a read-only Cypher query; one page of up to 1000 rows, and while `HasMore` is true, the next from `NextOffset` in `in.Offset` (REST only) |

### Auth

REST only: on the bridge transport each method returns a `*NotSupportedError`.
NAMS decides which credential may call each method, and refuses another with
403 (`ErrForbidden`).

| Method | Description | Credential |
|--------|-------------|------------|
| `ListAPIKeys(ctx)` | The caller's API keys, without their plaintext | user token or Admin API key |
| `CreateAPIKey(ctx, in)` | Create a key, returned with its plaintext | user token, or an API key that does not expire before the new key: an Admin API key, or a Lifecycle API key for a workspace that it created |
| `RevokeAPIKey(ctx, keyID)` | Revoke a key | user token or Admin API key |
| `RotateAPIKey(ctx, keyID)` | Replace a key with a new one, returned with its plaintext | user token |
| `RevealAPIKey(ctx, keyID)` | A stored key's plaintext | user token, or an Admin API key for itself only |
| `RefreshAccessToken(ctx, refreshToken)` | Exchange a refresh token for a new token pair | the refresh token |

No API key can rotate a key, itself included, and revealing another key needs a
user token. A Workspace API key, a Lifecycle API key and an MCP OAuth token can
reveal and rotate no key. The user token is the one that the `Workspace`
methods below need; the NAMS console manages the same keys.

`CreateAPIKey` takes a category: `workspace`, `admin` or `lifecycle`. A
Lifecycle API key creates, provisions and deletes workspaces, and creates
Workspace API keys for those that it created, but reads and writes no memory.
Only a user token or an Admin API key can create one. Each workspace that a
Lifecycle API key creates needs [a deadline](#workspace).

A new key lives 90 days, or `ExpiresInMinutes`, a whole number from 5 to 1440;
another value fails with a `*ValidationError` before any request.
`CreateAPIKey` and `RotateAPIKey` return the key's `ExpiresAt`, and a rotated
key gets the lifetime of the key that it replaces, from the start. An API key
cannot create a key that expires after it does, so an Admin or Lifecycle API key
that expires passes an `ExpiresInMinutes` that ends sooner: NAMS answers a longer
one, or none, with 400 `invalid_expires_in_minutes` (`ErrBadRequest`).

NAMS 2.5.0, as released, and earlier releases support neither: they ignore
`ExpiresInMinutes`, so the key lives 90 days and comes back without
`ExpiresAt`, and they answer the category `lifecycle` with 400.

### Skills

Hosted only: on the bridge transport each method returns a
`*NotSupportedError`. Each result has the fields that the pinned spec
declares for its response.

| Method | Description |
|--------|-------------|
| `GetCapabilities(ctx)` | The skill features this NAMS enables, and the publish thresholds |
| `Generate(ctx, scope, opts...)` | Start distilling a skill from a `SkillScope`; returns the `RunID` |
| `GetRun(ctx, runID)` | A distillation run's status, progress and scores |
| `List(ctx)` | The workspace's skills |
| `Get(ctx, skillID)` | A skill, its versions and the steps of its served version |
| `Review(ctx, skillID, decision, opts...)` | Approve or reject the latest version |
| `Publish(ctx, skillID)` | Publish the approved latest version |
| `Delete(ctx, skillID)` | Delete a skill with all its versions |
| `ListPublished(ctx)` | The published skills, as an agentskills.io discovery list |
| `Download(ctx, skillID, opts...)` | The skill's package as zip bytes |
| `Verify(ctx, skillID, opts...)` | Whether a version's attestation verifies |
| `ExplainProvenance(ctx, skillID, opts...)` | The sources that ground each claim and step |
| `GetDrift(ctx, skillID, opts...)` | The claims and steps whose sources were deleted or merged |
| `GetGovernance(ctx)` | An audit of the workspace's skills |
| `PreviewEdit(ctx, skillID, ops, opts...)` | The steps with an edit applied, and whether they are valid, without changing the skill |
| `CommitEdit(ctx, skillID, ops, opts...)` | Queue a run that applies an edit as a new version for review |
| `ExtractSubprocedure(ctx, skillID, stepIDs, opts...)` | Queue a run that lifts steps into a sub-procedure skill; `WithSubprocedureName` names it |

`WithSkillVersion(versionID)` picks the version that `Download`, `Verify`,
`ExplainProvenance`, `GetDrift`, `PreviewEdit` and `CommitEdit` read; without
it, NAMS reads the published version, else the latest.

### Reviews

The entity-resolution review queue: the pairs of entities that NAMS's
resolver found alike but did not merge. REST only: on the bridge transport
each method returns a `*NotSupportedError`.

| Method | Description |
|--------|-------------|
| `List(ctx, opts...)` | One page of pending, decided or skipped pairs; `Truncated` when NAMS returned as many as the limit |
| `GetStats(ctx)` | The queue's counts, top type conflicts and confidence distribution |
| `Decide(ctx, sourceID, targetID, action, opts...)` | Confirm, reject, redirect (`ReviewMergeInto`) or skip one pair |
| `Reopen(ctx, sourceID, targetID)` | Put a pair back in the queue, reversing its merge |

`Decide` and `Reopen` take the pair's source and target, as `List` returns
them, or as `BulkAddEntities` reports an entity that NAMS queued for review
(its `ID` and `DuplicateOf`), and compute its pairId as NAMS does.

### Ontology

REST only: on the bridge transport each method returns a `*NotSupportedError`.

| Method | Description |
|--------|-------------|
| `List(ctx)` | System templates and the workspace's own ontologies |
| `Get(ctx, ontologyID)` | One ontology with its version history |
| `GetVersion(ctx, ontologyID, revision)` | One revision of an ontology, with its document |
| `GetActive(ctx)` | The active document and the version it is bound to |
| `CloneTemplate(ctx, templateName)` | Copy a system template into the workspace |
| `Create(ctx, OntologyInput)` | Store a schema as a new ontology |
| `Update(ctx, ontologyID, OntologyInput)` | Store a schema as the next revision |
| `Activate(ctx, versionID)` | Bind a version for extraction |
| `Delete(ctx, ontologyID)` | Delete a workspace-owned ontology |
| `ImportDocument(ctx, ImportDocumentInput)` | Convert an external document into a draft, which NAMS does not store |
| `Diff(ctx, ontologyID, fromRevision, toRevision)` | How two revisions differ |
| `Migrate(ctx, ontologyID, MigrationSpec)` | Queue a migration that re-labels entities |
| `GetMigration(ctx, jobID)` | A migration job's progress |
| `ListPendingTypes(ctx, ...ListPendingTypesOption)` | The types that extraction met and the active version did not declare; `WithPendingTypesOntologyID` lists those of every version of one ontology, and refuses a blank id |
| `MapPendingType(ctx, ontologyID, pendingTypeID, target)` | Make a pending type an extraction alias of a declared type, in a new revision that `Activate` binds |

### Workspace

Hosted only: on the bridge transport each method returns a
`*NotSupportedError`. NAMS decides which credential may call each method, and
refuses another with 403 (`ErrForbidden`).

| Method | Description | Credential |
|--------|-------------|------------|
| `Create(ctx, in)` | Create a workspace, owned by the caller; `DeleteAfterMinutes` gives it a deadline | user token, Admin API key or Lifecycle API key |
| `List(ctx)` | The caller's workspaces, with the caller's role | any |
| `Get(ctx)` | The client's workspace | user token or Admin API key |
| `Rename(ctx, name)` | Rename the workspace | user token |
| `Delete(ctx)` | Delete the workspace and a managed database, permanently | user token, the API key that created the workspace, or an Admin API key when no key is on record as its creator |
| `Provision(ctx, opts...)` | Create the managed database; `WithRestoreFromArchive` restores a snapshot | user token, Admin API key, a Workspace API key with `AllowProvision`, or the Lifecycle API key that created the workspace |
| `Reprovision(ctx, opts...)` | Bring back a failed or deleted database, from the snapshot that `WithRestoreFromArchive` names | as `Provision` |
| `ListArchives(ctx)` | The snapshots `Provision` can restore | user token or Admin API key |
| `ListMembers(ctx)` | The workspace's members | user token or Admin API key |
| `InviteMember(ctx, in)` | Invite by `Email` or `UserID`, or give a member a new role | user token |
| `RemoveMember(ctx, userID)` | Remove a member | user token |
| `ListInvitations(ctx)` | The workspace's open invitations | user token |
| `RevokeInvitation(ctx, invitationID)` | Close a pending invitation | user token |
| `ListMyInvitations(ctx)` | The invitations the caller can accept | any |
| `AcceptInvitation(ctx, invitationID)` | Join the invitation's workspace | user token |
| `DeclineInvitation(ctx, invitationID)` | Close an invitation addressed to the caller | user token |
| `Leave(ctx, workspaceID)` | Leave a workspace | user token |
| `GetDatabase(ctx)` | The database mode and connection, without the password | user token or Admin API key |
| `SwitchDatabase(ctx, mode, opts...)` | Switch to managed, or to an external Neo4j named with `WithDatabaseConnection`; a result with `Retry` is managed already, and `Provision` continues | user token |
| `TestDatabaseConnection(ctx, conn)` | Test an external Neo4j without storing anything | user token |
| `RevealDatabaseCredentials(ctx)` | The database with its password | user token |
| `GetResolutionConfig(ctx)` / `SetResolutionConfig(ctx, cfg)` | The entity-resolution thresholds | any / user token |
| `GetRelationsConfig(ctx)` / `SetRelationsConfig(ctx, cfg)` | The typed-relation allowlist | any / user token |

On a workspace, the caller must also be an owner or admin, or an owner to
`Delete` it; reading the resolution and relations settings needs only
membership. A set sends only the fields that are not nil, and NAMS gives the
others its defaults, not their stored values.

NAMS records which API key created a workspace, and a key rotated from it
counts as the same key. An Admin API key provisions every workspace that its
user administers, but does not delete one that another key created. No key is on
record for a workspace that a user made, that NAMS made at sign-in, or that is
older than the record. A Lifecycle API key reads no memory, so `Connect` fails
with 403 (`ErrForbidden`): call the methods without it.

`Create` takes `DeleteAfterMinutes`, a whole number from 5 to 1440, for a
temporary workspace; another value fails with a `*ValidationError` before any
request. `Create`, `Get` and `List` return the deadline as `DeleteAt`. Once it
has passed, NAMS deletes the workspace in any status, with its database and no
snapshot, and revokes its API keys. NAMS looks for such workspaces about once an
hour, so one can live longer. A switch to an external database removes the
deadline.

A Lifecycle API key must send a deadline: without one NAMS answers 400
`invalid_delete_after_minutes` (`ErrBadRequest`). A self-hosted NAMS answers a
deadline with 409 `managed_provisioning_disabled` (`ErrConflict`), so a
Lifecycle API key creates no workspace there. A deleted workspace keeps its
name, and NAMS answers 409 `name_taken` when its owner uses that name again:
give each temporary workspace a name of its own.

NAMS 2.5.0, as released, and earlier releases ignore `DeleteAfterMinutes`, so
the workspace lives until you delete it and comes back without `DeleteAt`. They
have no Lifecycle API keys, and `Delete` needs a user token there.

A user token is an access token of the deployment's identity provider, as the
console sends it, or a NAMS access token that `Auth.RefreshAccessToken`
returns. Pass it with `WithAPIKey`, or return it from `WithTokenProvider` to
replace it when it expires. Name the workspace of an identity-provider token
with `WithWorkspaceID`; a NAMS access token acts on the workspace that it was
issued for. The SDK has no sign-in flow.

`RevealDatabaseCredentials` returns the database password. The client logs no
request or response body, and an error carries only NAMS's error body: keep
the result out of your logs too.

## TCK Compliance

```bash
# Run conformance server
MEMORY_ENDPOINT=http://localhost:3001 go run ./conformance

# Run Python TCK against it
pytest -m "bronze or silver or gold" --bridge-url http://localhost:3001
```

## License

Apache 2.0 — See [LICENSE](../../LICENSE).
