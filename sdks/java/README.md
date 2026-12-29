# Neo4j Agent Memory Java client

A non-opinionated Java client for the hosted Neo4j Agent Memory Service. The core artifact is `com.neo4jlabs:neo4j-nams:<version>`. Releases up to `java-v0.1.1` were released as `org.neo4j:agent-memory-client`. It uses the JDK HTTP client by default and can reuse an application's Spring `RestClient` or `WebClient`, or any other client wrapped in a custom transport. The framework dependencies are optional. The client uses whichever Jackson major the application provides at runtime, preferring Jackson 3 when both are usable.

The minimum version of Java is Java 17 (to align with the minimal requirement for Langchain4j or Spring Framework).

## Installation

The minimum setup to instantiate memory client and connect to `https://memory.neo4jlabs.com/` is:

```java
import java.util.Map;
import com.neo4jlabs.nams.MemoryClient;
import com.neo4jlabs.nams.conversation.CreateConversation;

import static com.neo4jlabs.nams.MemoryClient.await;

var client = MemoryClient.create();
var conversation = await(client.shortTerm().createConversation(
        new CreateConversation("<user>", Map.of("title", "Plan my next trip"))
    ));
```

The required dependencies are `neo4j-nams` itself with a required `jackson` for JSON processing. The `jackson` itself is usually supplied by the agentic framework.

```xml
<dependency>
  <groupId>com.neo4jlabs</groupId>
  <artifactId>neo4j-nams</artifactId>
  <version>${nams-version}</version>
</dependency>
<dependency>
  <groupId>tools.jackson.core</groupId>
  <artifactId>jackson-databind</artifactId>
  <version>3.1.5</version>
</dependency>
```

`com.fasterxml.jackson.core:jackson-databind` 2.19.0+ works instead of Jackson 3.

Verified supported application frameworks are:

- Spring AI 2.0+ (Jackson 3.1.4+, Spring Framework 7.0+).
- LangChain4j 1.0+ (its `langchain4j-core` brings Jackson 2.19+).
- Standalone applications that declare either major.

## Public API

The client groups its operations as the other SDKs in this repository do: `client.shortTerm()`, `client.longTerm()`, `client.reasoning()`, `client.query()`, `client.auth()`, `client.ontology()`, `client.reviews()`, `client.skills()`, and `client.workspace()`, plus `connect()`, `close()`, `clearAllData()`, and `deleteUserMemory(String)` on the client. The [method list](#methods) shows what each one does on each transport.

List one user's Conversations with `client.shortTerm().listConversations(new ListConversations(25, "alice"))`. It returns one page; pass its `nextCursor()` as the third component of the next `ListConversations` to read the next one. `longTerm().listEntities(request)` returns one `EntityPage`: pass its `nextCursor()` as the `cursor` of the next `ListEntities`, with the same sort, order and filters, to read the next one. `getConversation` and `getEntityGraph` have no cursor in NAMS, and report `truncated()` when they returned as many items as their limit; the graph's is the `truncated` that NAMS sends. `query().cypher(cypher, params, offset)` reads the rows from an offset, and its result carries `hasMore()` and `nextOffset()`. `reasoning().listTraces(new ListTraces(sessionId, limit, offset, userId))` returns one page of traces, 20 when no limit is given; while its `hasMore()` is true, read the next page from the offset plus the traces read. `ListEntities` also takes an `EntitySort`, a `SortOrder` and the creation times `from` and `to` as `Instant`s, which the client sends in UTC; `GetEntityGraph` takes a limit, a type and the same creation times. `longTerm().countEntities(userId)` counts the Entities, leaving out those merged into another. The bridge protocol has no cursor, offset, sort, order, creation time, graph type or graph limit: on the bridge each of them, a `ListTraces` offset and a Cypher offset above 0 fail the future with `NotSupportedException` without a request, and so does `countEntities`. See [ADR 0053](docs/adr/0053-refuse-on-the-bridge-the-paging-and-filter-options-that-only-nams-takes.md) and [ADR 0060](docs/adr/0060-page-entities-by-cursor-filter-the-graph-and-count-entities-over-rest.md).

Each operation whose NAMS route takes a user takes a user ID in every overload: a request record's `userId` component, or a trailing `String userId`. Pass null for no user, so that leaving it out shows at the call site. A read with a user returns only that user's memory, so shared Entities are left out; a read with a null user ID returns every user's memory and the shared one. `Entity.userId()` is the user whose memory holds the Entity, and null for a shared Entity. A create with a user puts the Entity in that user's memory, and without one shares it. A user ID scopes data for a trusted backend; it is not access control. A blank user ID throws `IllegalArgumentException`, and on the bridge any user ID but `createConversation`'s fails the future with `NotSupportedException` without a request. See [ADR 0050](docs/adr/0050-scope-each-operation-to-one-user.md).

```java
client.longTerm().addEntity(new NewEntity("Acme", "organization", null, "alice"));
var mine = MemoryClient.await(client.longTerm().searchEntities(new EntitySearch("Acme", null, 10, "alice")));
var acme = MemoryClient.await(client.longTerm().getEntityByName(new EntityLookup("Acme", "organization", "alice")));
```

`deleteUserMemory("alice")` deletes the User Memory of one user: the Conversations created with that user ID, with everything they own, and the Entities in that user's memory, with their aliases and relationships. Shared Entities and other users' memory stay. The service deletes in batches, and the client sends `DELETE /memory` again until the service answers `deleted`; the `UserMemoryDeletion` adds up what every call deleted. Each round can take up to about a minute, so an HTTP client that you supply needs a request timeout of at least 60 seconds for this call.

`clearAllData()` deletes the memory of the whole workspace, for every user:
Conversations and their messages, reasoning traces, steps and tool calls,
entities with their aliases, relationships and feedback, and skills. It asks for
no confirmation. The ontology, settings, members and API keys stay. The key
needs the `memory:write` and `entities:write` scopes. The service deletes in
batches, and on REST the client sends `DELETE /memory/all` again until the
service answers `deleted`. Each round can take up to about a minute. The client
sets no request timeout of its own, so an HTTP client that you supply needs a
request timeout of at least 60 seconds for this call, and a wait on its future
needs room for every round.

`MemoryClient.create()` uses the default configuration, that resolves environment settings: for the hosted REST API, `MEMORY_API_KEY` must contain a nonblank Workspace API key, or an Admin API key with a workspace ID. `MEMORY_ENDPOINT` is optional: when absent or blank, the client uses `https://memory.neo4jlabs.com/v1` and emits a WARN identifying the default URL on each successful build. Explicit builder settings take precedence over environment settings. The default JDK http transport is used.

A **Workspace API key** is bound to its workspace and needs no workspace ID; the service refuses another one with 403. An **Admin API key** is account-wide and names the workspace that it acts on with `workspaceId(String)`, or `MEMORY_WORKSPACE_ID` when the builder sets none; an absent or blank environment value means none, and an explicit blank one fails `build()`. The REST transport sends it as the `X-Workspace-Id` header on every request but those that act on the account: those of `auth()`, and the `workspace()` operations `create`, `list`, `listMyInvitations`, `acceptInvitation`, `declineInvitation` and `leave`. Without one, the service refuses an Admin key's workspace operations with 400 `workspace_id required`, and `connect()` fails with `BadRequestException`. One client acts on one workspace; the bridge transport sends none.

The only other factory is `MemoryClient.create(MemoryClientConfiguration)`. Use the fluent builder to override either setting; omitted settings still come from the environment:

```java
import com.neo4jlabs.nams.MemoryClient;
import com.neo4jlabs.nams.MemoryClientConfiguration;

var configuration = MemoryClientConfiguration.builder()
        .apiKey("<nams-api-key>")
        .baseUrl("https://memory.neo4jlabs.com/v1")
        .build();
var client = MemoryClient.create(configuration);
```

`apiKey(String)`, `baseUrl(String)` and `workspaceId(String)` override their environment variables. `tokenProvider(TokenProvider)` supplies the REST bearer token in place of the API key, which the REST API then does not need.

### REST and bridge transports

The client speaks two wire protocols. `transportMode(TransportMode)` selects one; the default, `TransportMode.AUTO`, picks REST when a segment of the base URL path is `v` followed by digits, such as `/v1`, and the TCK bridge protocol otherwise. `MemoryClientConfiguration.transportMode()` returns the resolved mode. The other SDKs in this repository use the same rule.

- **REST** calls the hosted Neo4j Agent Memory API and needs a Workspace API key.
- **Bridge** sends each operation as `POST {baseUrl}/{snake_case_method}`, the protocol of the TCK conformance servers and the TCK reference bridge, with the body that the TypeScript and Go clients send. It needs a base URL and no key; a configured key is sent as a bearer token. A Conversation's UUID is the bridge session ID. `deleteUserMemory`, which has no Bridge Method, and a user ID on any operation but `createConversation` fail with `NotSupportedException` before any request: the TCK bridge protocol gives no other Bridge Method a user.

```java
var bridge = MemoryClient.create(MemoryClientConfiguration.builder()
        .baseUrl("http://localhost:3001")
        .build());
```

Both transports use the configured HTTP client. See [ADR 0028](docs/adr/0028-speak-the-tck-bridge-protocol-as-a-second-transport.md) and [ADR 0029](docs/adr/0029-group-operations-into-the-namespaces-of-the-other-sdks.md) for the operation mapping.

MemoryClient and its namespaces define all supported domain operations. Applications can use these operations directly or through the live Conversation and Agent Step handles. Every returned handle is bound to the client that produced it. Alternate adapters implement MemoryClient and its namespaces and can construct those same handles from domain values.

| Package | Contents |
| --- | --- |
| com.neo4jlabs.nams | MemoryClient, MemoryClientConfiguration, TransportMode, default factories, and await helpers |
| com.neo4jlabs.nams.conversation | `ShortTermMemory`, Conversation, requests, Messages, Sessions, and Conversation Context |
| com.neo4jlabs.nams.reasoning | `ReasoningMemory`, Agent Steps, Conversation Traces, TCK Reasoning Traces, explanations, and Tool Calls |
| com.neo4jlabs.nams.entity | `LongTermMemory`, Entities, relationships, the entity graph, preferences, and facts |
| com.neo4jlabs.nams.query | `QueryConsole` and Cypher results |
| com.neo4jlabs.nams.auth | `AuthClient`, API keys, and access tokens |
| com.neo4jlabs.nams.user | User Memory deletion results |
| com.neo4jlabs.nams.exception | Client-owned failures |
| com.neo4jlabs.nams.http | The HTTP transport extension point (`HttpTransport`, `HttpCall`, `HttpResult`) and the internal `HttpMemoryClient` and `BridgeMemoryClient` |

```java
import java.util.ArrayList;
import java.util.Collections;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import com.neo4jlabs.nams.conversation.CreateConversation;
import com.neo4jlabs.nams.MemoryClient;
import com.neo4jlabs.nams.conversation.NewMessage;

import static com.neo4jlabs.nams.MemoryClient.await;

// Inside a method that declares throws Exception:
var client = MemoryClient.create();
var conversation = await(client.shortTerm().createConversation(
            new CreateConversation("<user>", Map.of("title", "Plan my next trip"))
        ));
await(conversation.addMessage(NewMessage.user("Find hotels in Catalonia")));
var recent = await(conversation.messages(20)); //get most recent messages
```

Messages accept string-valued metadata, which is returned on writes and reads:

```java
var message = await(conversation.addMessage(new NewMessage(
        com.neo4jlabs.nams.conversation.MessageRole.USER,
        "Find hotels in Catalonia", Map.of("source", "travel-planner", "priority", "high"))));
var source = message.metadata().get("source");
```

`NewMessage.metadata()` and `Message.metadata()` are immutable snapshots, empty
when metadata is absent or null. Existing constructors and the `user` and
`assistant` factories remain available. Single and bulk writes omit empty
metadata. The hosted service accepts only string values, with at most 8192 bytes
of keys and values combined; numbers, booleans, arrays, and nested objects are
outside its metadata contract.

### Methods

The TypeScript, Python, Go, C#, and R clients have the same methods in the same namespaces. On the bridge each method posts the Bridge Method in the table. On REST it calls the route in the table, or fails with `NotSupportedException` before any request where the hosted API has no route, as the TypeScript client does.

| Namespace | Method | Bridge Method | REST |
| --- | --- | --- | --- |
| client | `connect()` | `setup` | `GET /conversations?limit=1` |
| client | `close()` | none | none |
| client | `clearAllData()` | `clear_all_data` | `DELETE /memory/all`, again until the service answers `deleted` |
| client | `deleteUserMemory(userId)` | not supported | `DELETE /memory?userId=`, again until the service answers `deleted` |
| `shortTerm()` | `addMessage(sessionId, message)` | `add_message` | `POST /conversations/{id}/messages` |
| `shortTerm()` | `getConversation(sessionId[, limit])` | `get_conversation` | `GET /conversations/{id}/messages`, with `?limit=` when given |
| `shortTerm()` | `searchMessages(search)` | `search_messages` | `POST /conversations/{id}/search`, or `POST /messages/search` without a session or with a user |
| `shortTerm()` | `listSessions([limit])` | `list_sessions` | `GET /conversations?limit=` |
| `shortTerm()` | `deleteMessage(messageId)` | `delete_message` | not supported |
| `shortTerm()` | `clearSession(sessionId)` | `clear_session` | `DELETE /conversations/{id}` |
| `shortTerm()` | `createConversation(request)` | `create_conversation` | `POST /conversations` |
| `shortTerm()` | `listConversations(request)` | `list_conversations` | `GET /conversations?limit=`, with `&userId=` and `&cursor=` when given |
| `shortTerm()` | `getConversationMetadata(conversationId)` | `get_conversation_metadata` | `GET /conversations/{id}` |
| `shortTerm()` | `deleteConversation(conversationId[, purge])` | `clear_session`; not supported with a purge | `DELETE /conversations/{id}`, with `?purge=` when given |
| `shortTerm()` | `getExtractionStatus(conversationId)` | not supported | `GET /conversations/{id}/extraction-status` |
| `shortTerm()` | `getContext(conversationId)` | `get_context` | `GET /conversations/{id}/context` |
| `shortTerm()` | `bulkAddMessages(conversationId, messages)` | `bulk_add_messages` | `POST /conversations/{id}/messages/bulk` |
| `shortTerm()` | `getObservations(conversationId[, limit])` | `get_observations` | `GET /conversations/{id}/observations` |
| `shortTerm()` | `getReflections(conversationId)` | `get_reflections` | `GET /conversations/{id}/reflections` |
| `longTerm()` | `addEntity(entity)` | `add_entity`; not supported with properties | `POST /entities` |
| `longTerm()` | `bulkAddEntities(entities)` | not supported | `POST /entities/bulk` |
| `longTerm()` | `addPreference(preference)` | `add_preference` | not supported |
| `longTerm()` | `addFact(subject, predicate, object)` | `add_fact` | not supported |
| `longTerm()` | `searchEntities(search)` | `search_entities` | `POST /entities/search` |
| `longTerm()` | `searchPreferences(search)` | `search_preferences` | not supported |
| `longTerm()` | `getEntityByName(lookup)` | `get_entity_by_name` | `GET /entities/by-name`, with `&type=` and `&userId=` when given |
| `longTerm()` | `getRelatedEntities(lookup)` | `get_related_entities` | `GET /entities/{id}/related?depth=`, with `&relationshipType=`, `&limit=` and `&userId=` when given; a depth outside 1 through 3 is refused |
| `longTerm()` | `addRelationship(relationship)` | `add_relationship`; not supported with a confidence | `POST /relationships` |
| `longTerm()` | `bulkAddRelationships(relationships)` | not supported | `POST /relationships/bulk` |
| `longTerm()` | `expandGraph(expansion)` | not supported | `POST /graph/expand`; a depth outside 1 through 3 is refused |
| `longTerm()` | `mergeDuplicateEntities(sourceId, targetId[, canonicalName])` | `merge_duplicate_entities` | `POST /entities/{sourceId}/merge`, then, with a canonical name, `PUT /entities/{id}` on the Entity that remains |
| `longTerm()` | `listEntities(request)` | `list_entities`; not supported with a sort, an order, a cursor or a creation time | `GET /entities`, with `?type=`, `&limit=`, `&userId=`, `&sort=`, `&order=`, `&cursor=`, `&from=` and `&to=` when given |
| `longTerm()` | `countEntities(userId)` | not supported | `GET /entities/count`, with `?userId=` when given |
| `longTerm()` | `getEntity(entityId, userId)` | `get_entity` | `GET /entities/{id}`, with `?userId=` when given |
| `longTerm()` | `updateEntity(entityId, update)` | `update_entity` | `PUT /entities/{id}` |
| `longTerm()` | `deleteEntity(entityId)` | `delete_entity` | `DELETE /entities/{id}` |
| `longTerm()` | `setEntityFeedback(entityId, userScore, confirmed)` | `set_entity_feedback` | `PUT /entities/{id}/feedback` |
| `longTerm()` | `getEntityHistory(entityId, userId)` | `get_entity_history` | `GET /entities/{id}/history`, with `?userId=` when given |
| `longTerm()` | `mergeEntities(sourceId, targetId)` | `merge_entities` | `POST /entities/{sourceId}/merge` |
| `longTerm()` | `getEntityGraph(request)` | `get_entity_graph`; not supported with a limit, a user ID, a type or a creation time | `GET /entities/graph`, with `?limit=`, `&userId=`, `&type=`, `&from=` and `&to=` when given |
| `reasoning()` | `startTrace(sessionId, task)` or `startTrace(sessionId, trace)` | `start_trace` | `POST /reasoning/traces`, with the session as `conversationId` |
| `reasoning()` | `linkTraceToMessage(traceId, messageId)` | not supported | `PUT /reasoning/traces/{traceId}/message` |
| `reasoning()` | `addStep(traceId, step)` | `add_step` | `POST /reasoning/steps`, with the trace as `traceId`; the thought and the action are required |
| `reasoning()` | `recordToolCall(stepId, call)` | `record_tool_call` | `POST /reasoning/tool-calls` |
| `reasoning()` | `completeTrace(traceId[, completion])` | `complete_trace` | `POST /reasoning/traces/{traceId}/complete` |
| `reasoning()` | `getTraceWithSteps(traceId)` | `get_trace_with_steps` | `GET /reasoning/traces/{traceId}`; empty on a 404 |
| `reasoning()` | `listTraces(request)` | `list_traces` | `GET /reasoning/traces`, with the session as `conversationId`, and `?limit=`, `?offset=` and `?userId=` when given |
| `reasoning()` | `getToolStats([toolName])` | `get_tool_stats` | `GET /reasoning/tools/stats`, with `?toolName=` when given |
| `reasoning()` | `getSimilarTraces(task, limit, successOnly, userId)` or `getSimilarTraces(search)` | `get_similar_traces` | `POST /reasoning/traces/similar`, with the task as `query` and the session as `conversationId` |
| `reasoning()` | `searchSteps(search)` | not supported | `POST /reasoning/steps/search` |
| `reasoning()` | `recordStep(conversationId, step)` | `record_step` | `POST /reasoning/steps` |
| `reasoning()` | `listSteps(conversationId)` | `list_steps` | `GET /reasoning/steps?conversation_id=` |
| `reasoning()` | `explainStep(stepId)` | `explain_step` | `GET /reasoning/explain/{stepId}` |
| `reasoning()` | `getTraceByConversation(conversationId)` | `get_trace_by_conversation` | `GET /reasoning/trace/{conversationId}` |
| `reasoning()` | `getEntityProvenance(entityId)` | `get_entity_provenance` | `GET /reasoning/provenance/{entityId}` |
| `query()` | `cypher(cypher[, params[, offset]])` | `cypher_query` | `POST /query` |
| `auth()` | `listApiKeys()` | not supported | `GET /auth/api-keys` |
| `auth()` | `createApiKey(key)` | not supported | `POST /auth/api-keys` |
| `auth()` | `revokeApiKey(keyId)` | not supported | `DELETE /auth/api-keys/{id}` |
| `auth()` | `rotateApiKey(keyId)` | not supported | `POST /auth/api-keys/{id}/rotate` |
| `auth()` | `revealApiKey(keyId)` | not supported | `GET /auth/api-keys/{id}/reveal` |
| `auth()` | `refreshAccessToken(refreshToken)` | not supported | `POST /auth/refresh` |
| `ontology()` | `list()` | not supported | `GET /ontologies` |
| `ontology()` | `get(ontologyId)` | not supported | `GET /ontologies/{id}` |
| `ontology()` | `getVersion(ontologyId, revision)` | not supported | `GET /ontologies/{id}/versions/{revision}` |
| `ontology()` | `getActive()` | not supported | `GET /ontologies/active` |
| `ontology()` | `cloneTemplate(templateName)` | not supported | `POST /ontologies/{name}/clone` |
| `ontology()` | `create(revision)` | not supported | `POST /ontologies` |
| `ontology()` | `update(ontologyId, revision)` | not supported | `PUT /ontologies/{id}` |
| `ontology()` | `activate(versionId)` | not supported | `POST /ontologies/active` |
| `ontology()` | `delete(ontologyId)` | not supported | `DELETE /ontologies/{id}` |
| `ontology()` | `importDocument(document)` | not supported | `POST /ontologies/import` |
| `ontology()` | `diff(ontologyId, fromRevision, toRevision)` | not supported | `GET /ontologies/{id}/diff?from=&to=` |
| `ontology()` | `migrate(ontologyId, spec)` | not supported | `POST /ontologies/{id}/migrate` |
| `ontology()` | `getMigration(jobId)` | not supported | `GET /ontologies/migrations/{job_id}` |
| `ontology()` | `listPendingTypes()` | not supported | `GET /ontologies/pending-types` |
| `ontology()` | `listPendingTypes(ontologyId)` | not supported | `GET /ontologies/{id}/pending-types` |
| `ontology()` | `mapPendingType(ontologyId, pendingTypeId, target)` | not supported | `POST /ontologies/{id}/pending-types/{ptId}/map` |
| `reviews()` | `list()` or `list(request)` | not supported | `GET /reviews`, with `status`, `band`, `limit` and `offset` when given |
| `reviews()` | `getStats()` | not supported | `GET /reviews/stats` |
| `reviews()` | `decide(sourceId, targetId, action)` or `decide(request)` | not supported | `POST /reviews/{pairId}/decision` |
| `reviews()` | `reopen(sourceId, targetId)` | not supported | `POST /reviews/{pairId}/reopen` |
| `skills()` | `getCapabilities()` | not supported | `GET /skills/capabilities` |
| `skills()` | `generate(scope)` or `generate(request)` | not supported | `POST /skills/generate` |
| `skills()` | `getRun(runId)` | not supported | `GET /skills/runs/{id}` |
| `skills()` | `list()` | not supported | `GET /skills` |
| `skills()` | `get(skillId)` | not supported | `GET /skills/{id}` |
| `skills()` | `review(skillId, decision[, feedback])` | not supported | `POST /skills/{id}/review` |
| `skills()` | `publish(skillId)` | not supported | `POST /skills/{id}/publish` |
| `skills()` | `delete(skillId)` | not supported | `DELETE /skills/{id}` |
| `skills()` | `listPublished()` | not supported | `GET /skills/published` |
| `skills()` | `download(skillId[, versionId])` | not supported | `GET /skills/{id}/download`, with `?version=` when given |
| `skills()` | `verify(skillId[, versionId])` | not supported | `GET /skills/{id}/verify`, with `?version=` when given |
| `skills()` | `explainProvenance(skillId[, versionId])` | not supported | `GET /skills/{id}/explain-provenance`, with `?version=` when given |
| `skills()` | `getDrift(skillId[, versionId])` | not supported | `GET /skills/{id}/drift`, with `?version=` when given |
| `skills()` | `getGovernance()` | not supported | `GET /skills/governance` |
| `skills()` | `previewEdit(skillId, ops[, versionId])` | not supported | `POST /skills/{id}/edit` |
| `skills()` | `commitEdit(skillId, ops[, versionId])` | not supported | `POST /skills/{id}/edit/commit` |
| `skills()` | `extractSubprocedure(skillId, stepIds[, name])` | not supported | `POST /skills/{id}/extract-subprocedure` |
| `workspace()` | `create(name)`, `create(workspace)` | not supported | `POST /workspaces` |
| `workspace()` | `list()` | not supported | `GET /users/me/workspaces` |
| `workspace()` | `get()` | not supported | `GET /workspace` |
| `workspace()` | `rename(name)` | not supported | `PUT /workspace` |
| `workspace()` | `delete()` | not supported | `DELETE /workspace` |
| `workspace()` | `provision([restoreFromArchive])` | not supported | `POST /workspace/provision` |
| `workspace()` | `reprovision([restoreFromArchive])` | not supported | `POST /workspace/reprovision` |
| `workspace()` | `listArchives()` | not supported | `GET /workspace/archives` |
| `workspace()` | `listMembers()` | not supported | `GET /workspace/members` |
| `workspace()` | `inviteMember(invitation)` | not supported | `POST /workspace/members` |
| `workspace()` | `removeMember(userId)` | not supported | `DELETE /workspace/members/{userId}` |
| `workspace()` | `listInvitations()` | not supported | `GET /workspace/invitations` |
| `workspace()` | `revokeInvitation(invitationId)` | not supported | `DELETE /workspace/invitations/{invitationId}` |
| `workspace()` | `listMyInvitations()` | not supported | `GET /users/me/invitations` |
| `workspace()` | `acceptInvitation(invitationId)` | not supported | `POST /users/me/invitations/{invitationId}/accept` |
| `workspace()` | `declineInvitation(invitationId)` | not supported | `POST /users/me/invitations/{invitationId}/decline` |
| `workspace()` | `leave(workspaceId)` | not supported | `DELETE /users/me/workspaces/{workspaceId}` |
| `workspace()` | `getDatabase()` | not supported | `GET /workspace/database` |
| `workspace()` | `switchDatabase(mode[, connection])` | not supported | `PUT /workspace/database` |
| `workspace()` | `testDatabaseConnection(connection)` | not supported | `POST /workspace/database/test` |
| `workspace()` | `revealDatabaseCredentials()` | not supported | `GET /workspace/database/credentials` |
| `workspace()` | `getResolutionConfig()` | not supported | `GET /workspace/resolution` |
| `workspace()` | `setResolutionConfig(config)` | not supported | `PUT /workspace/resolution` |
| `workspace()` | `getRelationsConfig()` | not supported | `GET /workspace/relations` |
| `workspace()` | `setRelationsConfig(config)` | not supported | `PUT /workspace/relations` |

The parts that only the hosted service takes are REST only, and the bridge fails with `NotSupportedException` before any request when one is given: a `NewReasoningTrace`'s metadata and triggering message, a `NewAgentStep`'s Reasoning Trace and metadata, a `NewToolCall`'s triggering message and touched Entities, a `TraceCompletion`'s error kind, metrics and related Entities, and a `TraceSearch`'s minimum score and Session. See [ADR 0051](docs/adr/0051-carry-the-reasoning-parts-that-only-nams-takes-and-search-steps-over-rest.md). So are the type of an `EntitySearch` and of an `EntityLookup`, and the paging options above. See [ADR 0053](docs/adr/0053-refuse-on-the-bridge-the-paging-and-filter-options-that-only-nams-takes.md).

`getRelatedEntities` returns a `RelatedEntityList`: each `RelatedEntity` holds the `Entity` and its hop count, nearest first, and `truncated()` tells that the service reached more Entities than the limit. On the bridge the hop count is empty, `truncated()` is false, and a limit fails with `NotSupportedException` before any request. It replaces `getRelatedEntities(UUID)` and `getRelatedEntities(UUID, String, int)`, which returned a `List<Entity>`; see [ADR 0055](docs/adr/0055-read-related-entities-over-rest-with-their-hop-counts.md).

`bulkAddEntities` and `bulkAddRelationships` return the service's counts and one outcome per item, in the order sent: an item that the service did not write carries its error, and the future completes normally, since the service wrote the others. The service takes at most 100 items, and refuses a longer or empty list with `BadRequestException`. Each `NewEntity` and `NewRelationship` carries its own user ID. A `NewEntity`'s properties go to the service with their keys as written; on the bridge they fail with `NotSupportedException` before any request. `expandGraph` returns the new neighbours of a node of any memory label, each an `ExpandedNode` with its labels and properties, the relationships among them, the node and the loaded nodes, and `truncated`, `total` and `shown`. See [ADR 0056](docs/adr/0056-add-entities-and-relationships-in-bulk-and-expand-the-graph-over-rest.md).

REST routes are relative to the base URL, such as `https://memory.neo4jlabs.com/v1`. The `Conversation` handle offers `addMessage`, `addMessages`, `messages` (newest first), `context`, `recordStep`, `trace`, and `delete`, and the `AgentStep` handle offers `recordToolCall` and `explanation`; each calls the method above with the handle's identity.

`ontology()` reads and writes the Ontologies that extraction validates against, with the fields that the pinned spec declares, so `update(id, new NewOntologyRevision(version.document()))` keeps them all. A version's schema is its `document()`, which the service sends as JSON text, or, from `getVersion`, parsed beside the version. See [ADR 0048](docs/adr/0048-manage-ontologies-over-rest.md) and [ADR 0054](docs/adr/0054-type-skills-results-and-catch-up-ontology-and-workspace-answers.md).

A type that extraction meets and the active version does not declare is a `PendingType`. `listPendingTypes()` lists those of the active version and `listPendingTypes(ontologyId)` those of every version of one Ontology, the most often seen first, and a blank Ontology ID throws `IllegalArgumentException`; a status is the string that the service sends. `mapPendingType` makes one an extraction alias of a declared entity type, in a new revision that `activate` binds. See [ADR 0058](docs/adr/0058-list-and-map-pending-types-over-rest.md).

`reviews()` works the entity-resolution review queue: the pairs of Entities that the service's resolver found alike but did not merge, across every user's memory in the workspace. `list` returns one `ReviewPage`, and `truncated()` tells that the service returned as many pairs as the limit, 50 when none is given. `decide` and `reopen` take the pair's source and target, as a `ReviewPair` names them or as `bulkAddEntities` reports an Entity that the service queued for review (its identity and `duplicateOf`), and compute the pair's `pairId` as the service does. A confirm or a redirect merges the source away; `reopen` reverses the merge. See [ADR 0057](docs/adr/0057-work-the-entity-resolution-review-queue-over-rest.md).

Each `skills()` method returns a record with the fields that the pinned spec declares for its answer, named as NAMS names them, and `download` the package's zip bytes. A value that NAMS sends as null is null, and a list that it leaves out is empty. An edit is a list of `SkillEditOp`. See [ADR 0049](docs/adr/0049-manage-skills-on-rest-only-as-nams-returns-them.md) and [ADR 0054](docs/adr/0054-type-skills-results-and-catch-up-ontology-and-workspace-answers.md).

NAMS decides which credential may call each `workspace()` method, and refuses another with `ForbiddenException`. Any credential can call `list`, `listMyInvitations`, `getResolutionConfig` and `getRelationsConfig`; a user token, an Admin API key or a Lifecycle API key `create`; a user token or an Admin API key `get`, `listArchives`, `listMembers` and `getDatabase`; those, a Workspace API key created with `allowProvision`, or the Lifecycle API key that created the workspace, `provision` and `reprovision`; a user token, the API key that created the workspace, or an Admin API key when no key is on record as its creator, `delete`; and only a user token every other method. On a workspace, the caller must also be an owner or admin, or an owner to `delete` it; reading the resolution and relations settings needs only membership. A user token is an access token of the deployment's identity provider, as the console sends it, or a NAMS access token that `auth().refreshAccessToken` returns. Pass it to `apiKey(String)`, or supply it from a `TokenProvider`, set with `tokenProvider(TokenProvider)`, which the REST transport asks for a token before each request; a NAMS access token acts on the workspace that it was issued for. The client has no sign-in flow. `revealDatabaseCredentials()` returns the database password: the client logs no request or response body, so keep the result out of your logs too. A switch to managed whose database is still starting returns a `DatabaseSwitch` with `retry()` true: the workspace is managed already, and `provision()` continues the work. See [ADR 0052](docs/adr/0052-administer-workspaces-on-rest-only-with-a-user-token.md) and [ADR 0054](docs/adr/0054-type-skills-results-and-catch-up-ontology-and-workspace-answers.md).

NAMS records which API key created a workspace, and a key rotated from it counts as the same key. An Admin API key provisions every workspace that its user administers, but does not delete one that another key created. No key is on record for a workspace that a user made, that NAMS made at sign-in, or that is older than the record. A Lifecycle API key reads no memory, so `connect()` fails with `ForbiddenException`: call the methods without it.

`create` takes a `NewWorkspace`, whose `deleteAfterMinutes`, 5 through 1440, makes the workspace temporary; on REST another value throws `IllegalArgumentException` before any request. `create`, `get` and `list` return the deadline as `deleteAt`. Once it has passed, NAMS deletes the workspace in any status, with its database and no snapshot, and revokes its API keys. NAMS looks for such workspaces about once an hour, so one can live longer. A switch to an external database removes the deadline. A Lifecycle API key must send a deadline: without one NAMS answers 400 `invalid_delete_after_minutes` (`BadRequestException`). A self-hosted NAMS answers a deadline with 409 `managed_provisioning_disabled` (`ConflictException`), so a Lifecycle API key creates no workspace there. A deleted workspace keeps its name, and NAMS answers 409 `name_taken` when its owner uses that name again: give each temporary workspace a name of its own. NAMS 2.5.0, as released, and earlier releases ignore `deleteAfterMinutes`, so the workspace lives until you delete it and comes back without `deleteAt`. They have no Lifecycle API keys, and `delete` needs a user token there. See [ADR 0063](docs/adr/0063-give-a-workspace-a-deadline.md).

NAMS decides which credential may call each `auth()` method too, and refuses another with `ForbiddenException`. `listApiKeys` and `revokeApiKey` take a user token or an Admin API key. `rotateApiKey` takes a user token: no API key can rotate a key, itself included. `revealApiKey` takes a user token, or an Admin API key that reveals itself: revealing another key needs a user token. A Workspace API key, a Lifecycle API key and an MCP OAuth token can reveal and rotate no key. `createApiKey` takes a user token, or an API key that does not expire before the new key: an Admin API key, or a Lifecycle API key for a workspace that it created. The user token is the one that `workspace()` needs; the NAMS console manages the same keys.

`createApiKey` takes a `NewApiKey`, whose category is `WORKSPACE`, `ADMIN` or `LIFECYCLE`. A Lifecycle API key creates, provisions and deletes workspaces, and creates Workspace API keys for those that it created, but reads and writes no memory. Only a user token or an Admin API key can create one. Each workspace that a Lifecycle API key creates needs a deadline.

A new key lives 90 days, or `expiresInMinutes`, 5 through 1440; on REST another value throws `IllegalArgumentException` before any request. `createApiKey` and `rotateApiKey` return the key's `expiresAt`, and a rotated key gets the lifetime of the key that it replaces, from the start. An API key cannot create a key that expires after it does, so an Admin or Lifecycle API key that expires passes an `expiresInMinutes` that ends sooner: NAMS answers a longer one, or none, with 400 `invalid_expires_in_minutes` (`BadRequestException`). NAMS 2.5.0, as released, and earlier releases support neither: they ignore `expiresInMinutes`, so the key lives 90 days and comes back without `expiresAt`, and they answer the category `LIFECYCLE` with 400. See [ADR 0062](docs/adr/0062-give-an-api-key-a-lifetime-and-the-lifecycle-category.md).

On REST, the `Relationship` that `addRelationship` returns carries what the service reports: `predicate`, the type as written when the service stored the relationship under its fallback type `RELATED_TO`; `confidence`; and `created`, false when the service re-asserted a relationship that already existed. The bridge transport leaves the three null. See [ADR 0038](docs/adr/0038-return-what-nams-reports-for-a-relationship.md).

`addRelationship` takes a `NewRelationship`, the record of `bulkAddRelationships`, whose confidence it sends, above 0 and at most 1; without one, the service stores 1. A confidence of 0 or below or above 1, which the service refuses, and NaN or an infinity, which JSON cannot carry, throw `IllegalArgumentException` before any request, on both transports, in `addRelationship` and in `bulkAddRelationships`, where one such item fails the whole call. On the bridge a confidence fails with `NotSupportedException` before any request. See [ADR 0059](docs/adr/0059-send-a-relationships-confidence-when-it-is-added.md) and [ADR 0061](docs/adr/0061-refuse-a-relationships-confidence-outside-the-services-range.md).

### Supplying and configuring http transport

The library does not enforce a single HTTP client and allows supplying own's configuration (for example with a desired observability or headers set-up). The supplied client is used as configured, including its executor, proxy,  timeouts, and TLS settings. The last HTTP client setter wins. The memory client never closes injected clients or executors; their lifecycle belongs to the application. The client's own retries are described under [Failures and retries](#failures-and-retries); a transport adds none.

#### Using a JDK Http Client

Use `jdkHttpClient(HttpClient)` to supply a configured JDK HTTP client:

```java
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.concurrent.Executors;

var executor = Executors.newCachedThreadPool();
var httpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(10))
        .executor(executor)
        .build();
var client = MemoryClient.create(MemoryClientConfiguration.builder()
        .apiKey("<workspace-api-key>")
        .baseUrl("https://memory.neo4jlabs.com/v1")
        .jdkHttpClient(httpClient)
        .build());
```

#### Using a Spring RestClient

Supply an application-built `RestClient` and an executor for its blocking exchanges. For example, in Spring Boot:

```java
@Bean
MemoryClient memoryClient(RestClient.Builder restClientBuilder, AsyncTaskExecutor applicationTaskExecutor) {
    return MemoryClient.create(MemoryClientConfiguration.builder()
            .restClient(restClientBuilder.build(), applicationTaskExecutor)
            .build());
}
```

The client is used as configured. Its interceptors, observation registry, request-factory timeouts, TLS settings, default headers, cookies, and `defaultRequest` customizations all apply to memory requests. Observations are tagged with route templates such as `/v1/conversations/{conversationId}`. The memory configuration supplies absolute service URLs, so the RestClient's base URL does not apply, and the memory client's `Authorization`, `Accept`, and `Content-Type` headers replace same-named headers. Everything else you configure is sent to the memory service, including a default API version: a path-segment version inserter rewrites memory URLs too. Inject a client meant for the memory service rather than one carrying another service's credentials or tenant headers. Status handlers do not apply; non-success responses retain their headers and are mapped to the memory client's exceptions.

Requests with String URI variables, such as user IDs, use the memory client's strict percent encoding while retaining template observation tags. For these requests, a Spring `UriBuilderFactory` still parses the template but does not expand variables or transform the resulting URI. Its custom URI transformations therefore do not apply. Requests containing only UUID and integer variables continue using the application's factory expansion.

Blocking exchanges run on the supplied executor, which holds one thread per request in flight; the returned futures still never block the caller. On Java 21 with `spring.threads.virtual.enabled=true`, Spring Boot's `applicationTaskExecutor` runs on virtual threads, which makes those waiting threads cheap. The memory client closes neither the RestClient nor the executor, and the last HTTP client setter wins. 

#### Using a Spring WebClient

Supply an application-built `WebClient`. Its exchanges do not block, so it needs no executor. For example, in a Spring Boot WebFlux application:

```java
@Bean
MemoryClient memoryClient(WebClient.Builder webClientBuilder) {
    return MemoryClient.create(MemoryClientConfiguration.builder()
            .webClient(webClientBuilder.build())
            .build());
}
```

The client is used as configured, as a RestClient is. Its filters, observation registry, connector settings, default headers, cookies, and `defaultRequest` customizations apply, and observations are tagged with route templates. Its base URL and status handlers do not apply, and the memory headers replace same-named headers.

Response bodies are buffered through the client's codecs, so its in-memory buffer limit bounds memory responses: 256 KB by default, or `spring.codec.max-in-memory-size` in Spring Boot. A larger response, such as a long message history, fails with `MemoryClientException` caused by `DataBufferLimitException`. Raise the limit if you read large histories.

#### In a LangChain4j application

There is no setter for a LangChain4j `HttpClient`. Its `HttpMethod` has no PUT, which `updateEntity` and `setEntityFeedback` send, and it drops the headers of a non-2xx response, including `Retry-After`. Supply a JDK `HttpClient` through `jdkHttpClient(...)`, or a Spring client, instead.

#### Bringing your own HTTP transport

To use an HTTP client without a built-in setter, such as OkHttp, Apache  HttpClient, or Vert.x, wrap it in an implementation of `com.neo4jlabs.nams.http.HttpTransport` and pass it to
`MemoryClientConfiguration.Builder.httpTransport(...)`. The `com.neo4jlabs.nams.http` package is the extension point: `HttpTransport`, the `HttpCall` it receives, and the `HttpResult` it returns. `HttpMemoryClient`, in the same package, is the memory client's implementation and not part of the extension point.

The memory client keeps routes, authentication, JSON, failure mapping, and logging; a transport only moves bytes. Each memory request reaches `send(HttpCall)` as a method (`GET`, `POST`, `PUT` or `DELETE`), an absolute URI, the memory headers, and a body. A `POST` or `PUT` has a `ByteArrayBody`; a `GET` or `DELETE` has `NoBody`. `uri()` gives the expanded URI; `uriTemplate()` and `uriVariables()` give the route template for clients that tag requests by route. The transport sends the request through the wrapped client and completes the returned future with the response's status, headers, and body bytes.

A transport must:

- return from `send` without waiting on I/O. Adapt an asynchronous client's
  callback or future; run a blocking client's exchange on an executor the
  application supplies.
- complete with an `HttpResult` for every HTTP response, including 4xx and 5xx.
  The memory client turns those into `MemoryServiceException` with their status
  and headers; a failed future loses both.
- send to `call.uri()` with `call.headers()`, letting them replace same-named
  headers the wrapped client would add. Anything else the wrapped client adds,
  such as default headers, cookies, or interceptor headers, is sent as configured.
- send `HttpCall.NoBody` as no request body, and the `body()` bytes of any other
  body unchanged.
- perform no retries, and never close the wrapped client or executor.
- treat cancellation as best effort. Cancelling an operation's future does not
  currently reach the transport.
- report a short, kebab-case `name()`, such as `okhttp`, that does not reuse a
  built-in name. It appears as `transport=` in the `client.initialized` event.

Failures need no translation: an exception thrown by `send` or a failed future becomes a `MemoryClientException` that keeps the original exception as its cause. To check a transport, run it against a stub server such as WireMock and confirm that requests carry the memory headers and that non-success responses arrive as `MemoryServiceException`.

## Failures and retries

A non-success response fails the operation with a `MemoryServiceException`, which carries the operation, `statusCode()`, the response headers and content type, and a bounded body excerpt. Over REST, these statuses have their own subclass:

| Status | Exception |
| --- | --- |
| 400 | `BadRequestException` |
| 400 `invalid_limit` | `InvalidLimitException`, a `BadRequestException` whose `max()` is the largest limit the service accepts |
| 401 | `AuthenticationException` |
| 403 | `ForbiddenException`, an `AuthenticationException` |
| 409 | `ConflictException` |
| 422 | `UnprocessableEntityException` |
| 424 | `ExternalDatabaseException` |
| 429 | `RateLimitException` |
| 503 | `ServiceUnavailableException` |

A write whose type the active Ontology does not declare, or that lacks a property the Ontology requires, fails with `UnprocessableEntityException` whose `code()` is `schema_violation`; its body excerpt holds the rest of what NAMS reports, such as `declared_types`.

Any other status, 404 included, stays a `MemoryServiceException`; the bridge transport uses it for every status. `code()` returns the NAMS error code, such as `database_busy`, and `retryAfter()` the `Retry-After` delay when the response gives it in seconds; an HTTP date counts as absent. A REST failure's message reads `<operation> failed: HTTP <status>: <code>: <text>`, for example `listConversations failed: HTTP 409: database_busy: the workspace database is busy`, leaving out the code and text when the body has neither; a bridge failure's reads `<operation> failed with HTTP <status>`.

The REST client sends a request again, at most `maxRetries` times (default 2; `maxRetries(0)` turns it off), in two cases:

- NAMS refused it before acting and said when to try again: a 409 `database_busy`, a 429 `rate_limited`, or a 503 `writes_paused` or `user_partition_not_ready`, each with `Retry-After`. The client waits that long, unless it is longer than `maxRetryWait` (default 120 seconds), in which case the operation fails at once with `retryAfter()` set. This applies to POST too.
- A GET, PUT or DELETE failed in the transport with an I/O error or a timeout. The client waits 0.5 seconds, then 1 second. A POST is not sent again, because NAMS may have applied it.

Nothing else is retried: not a 5xx, not a 429 with another code, and not a refusal without `Retry-After`. Waits hold no thread. Cancelling an operation's future stops any wait and further attempt, but does not abort an exchange already in flight. One `operation.completed` event covers every attempt.

```java
var client = MemoryClient.create(MemoryClientConfiguration.builder()
        .maxRetries(2)
        .maxRetryWait(Duration.ofSeconds(120))
        .build());
```

## Blocking helper

`MemoryClient.await(future)` returns a future's value, including null for a successful void operation. `MemoryClient.await(future, Duration)` supplies a timeout for that call.`NAMS_AWAIT_TIMEOUT_SECONDS` configures the default wait in positive whole seconds. It is read once on first use of `await(future)` and defaults to 300 seconds when absent, blank, malformed, nonpositive, or too large, so that the longest retry waits fit inside it. An explicit positive `Duration` bypasses it and supports subsecond waits.

```java
import static com.neo4jlabs.nams.MemoryClient.await;

import java.time.Duration;
import java.util.UUID;
import com.neo4jlabs.nams.MemoryClient;

public final class ReadConversationMessages {
    public static void main(String[] args) {
        var client = MemoryClient.create();
        var conversationId = UUID.fromString(args[0]);

        // Uses NAMS_AWAIT_TIMEOUT_SECONDS, falling back to 300 seconds.
        var conversation = await(client.shortTerm().getConversationMetadata(conversationId));

        // Overrides the default for this call and returns List<Message> directly.
        var messages = await(conversation.messages(20), Duration.ofSeconds(5));
        messages.forEach(message -> System.out.println(message.content()));
    }
}
```

## Logging

The client uses JDK `System.Logger`. To capture these events with Logback, add the JDK Platform Logging bridge and Logback backend to the **application's** dependencies. The bridge routes `System.Logger` through SLF4J. [SLF4J documents the bridge here](https://www.slf4j.org/manual.html#jep264).

```xml
<dependency>
  <groupId>org.slf4j</groupId>
  <artifactId>slf4j-jdk-platform-logging</artifactId>
  <version>2.0.20</version>
  <scope>runtime</scope>
</dependency>
<dependency>
  <groupId>ch.qos.logback</groupId>
  <artifactId>logback-classic</artifactId>
  <version>1.5.38</version>
  <scope>runtime</scope>
</dependency>
```

The log entries are structured and follow the example below: `event=client.initialized transport=jdk-http json=jackson3 baseUrl=https://memory.neo4jlabs.com/v1`.
The `transport` is `jdk-http`, `spring-rest-client`, `spring-web-client`, or a custom transport's name, depending on the configured HTTP client. The `json` field is `jackson3` or `jackson2`, depending on the usable codecs on the classpath. 

Additionally, at DEBUG the client can emit these diagnostic summaries (values are illustrative):

```text
event=operation.started operation=listConversations callId=7
event=operation.completed operation=listConversations callId=7 outcome=success durationMs=12 status=200 requestId=req-123 resultCount=2
event=operation.started operation=getConversation callId=8
event=operation.completed operation=getConversation callId=8 outcome=failure durationMs=9 status=404 phase=http errorType=MemoryServiceException
```

## Building examples

The default Maven reactor builds the client and conformance modules on Java 17.
The travel advisor examples require JDK 25 and are included through the opt-in
`examples` profile. From `sdks/java`, run:

```sh
mvn -Pexamples clean test
```

To package one example and its dependencies:

```sh
mvn -Pexamples -pl examples/langchain4j-travel-advisor -am package
mvn -Pexamples -pl examples/spring-ai-travel-advisor -am package
```

Client Tests runs the default reactor on Java 17 and the examples profile in a
separate Java 25 job. Release and TCK builds use the default reactor.

## Releasing

The Java client is released with the other five SDKs, at one version, when a
`vX.Y.Z` tag is pushed; see [Releasing](../../docs/maintaining.md#releasing). The
`revision` property in `sdks/java/pom.xml` holds that version, without
`-SNAPSHOT`.

The [Release](../../.github/workflows/release.yml) workflow builds the tag with
the `release` profile of `neo4j-nams/pom.xml`:

```sh
mvn -f sdks/java/pom.xml -B -Prelease -pl neo4j-nams -DskipTests deploy
```

This stages the jar, the sources and javadoc jars and the flattened POM in
`sdks/java/neo4j-nams/target/staging-deploy`. In the `release` environment,
`mvn -Prelease -pl neo4j-nams jreleaser:deploy` then signs them with the
`GPG_*` secrets and publishes them to Maven Central with the
`MAVEN_CENTRAL_*` secrets. The parent `com.neo4jlabs:neo4j-nams-parent` and
`com.neo4jlabs:neo4j-nams-conformance` are never published. The GitHub
Release of the tag carries the same four files, with their SHA-256 sums in
`SHA256SUMS`.
