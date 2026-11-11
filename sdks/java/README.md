# Neo4j Agent Memory Java client

A non-opinionated Java client for the hosted Neo4j Agent Memory Service. The core artifact is `com.neo4jlabs:neo4j-nams:<version>`. Releases up to `java-v0.1.1` were released as `org.neo4j:agent-memory-client`. It uses the JDK HTTP client by default and can reuse an application's Spring `RestClient` or `WebClient`, its LangChain4j `HttpClient`, or any other client wrapped in a custom transport. The framework dependencies are optional. The client uses whichever Jackson major the application provides at runtime, preferring Jackson 3 when both are usable.

The minimum version of Java is Java 17 (to align with the minimal requirement for Langchain4j or Spring Framework).

## Installation

The minimum setup to instantiate memory client and connect to `https://memory.neo4jlabs.com/` is:

```java
import com.neo4jlabs.nams.MemoryClient;
import com.neo4jlabs.nams.MemoryClientConfiguration;

var client = MemoryClient.create();
var conversation = client.shortTerm().createConversation(
        new CreateConversation("<user>", Map.of("title", "Plan my next trip"))
    );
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

The client groups its operations as the other SDKs in this repository do: `client.shortTerm()`, `client.longTerm()`, `client.reasoning()`, `client.query()`, and `client.auth()`, plus `connect()`, `close()`, `clearAllData()`, and `deleteUserMemory(String)` on the client. The [method list](#methods) shows what each one does on each transport.

List one user's Conversations with `client.shortTerm().listConversations(new ListConversations(25, "alice"))`.

Delete one user's User Memory with one service call per invocation. An incomplete
result means the service ran out of time; the caller decides whether to repeat:

```java
var deletion = MemoryClient.await(client.deleteUserMemory("alice"));
while (!deletion.complete()) {
    deletion = MemoryClient.await(client.deleteUserMemory("alice"));
}
```

`MemoryClient.create()` uses the default configuration, that resolves environment settings: for the hosted REST API, `MEMORY_API_KEY` must contain a nonblank Workspace API key. `MEMORY_ENDPOINT` is optional: when absent or blank, the client uses `https://memory.neo4jlabs.com/v1` and emits a WARN identifying the default URL on each successful build. Explicit builder settings take precedence over environment settings. The default JDK http transport is used.

The client expects a **Workspace API key** bound to the target workspace. It does not yet support an Admin key combined with an explicitly provided workspace ID.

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

`apiKey(String)` and `baseUrl(String)` override their environment variables.

### REST and bridge transports

The client speaks two wire protocols. `transportMode(TransportMode)` selects one; the default, `TransportMode.AUTO`, picks REST when a segment of the base URL path is `v` followed by digits, such as `/v1`, and the TCK bridge protocol otherwise. `MemoryClientConfiguration.transportMode()` returns the resolved mode. The other SDKs in this repository use the same rule.

- **REST** calls the hosted Neo4j Agent Memory API and needs a Workspace API key.
- **Bridge** sends each operation as `POST {baseUrl}/{snake_case_method}`, the protocol of the TCK conformance servers and the TCK reference bridge, with the body that the TypeScript and Go clients send. It needs a base URL and no key; a configured key is sent as a bearer token. A Conversation's UUID is the bridge session ID. Only `deleteUserMemory`, which has no Bridge Method, fails with `NotSupportedException` before any request.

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
conversation.addMessage(NewMessage.user("Find hotels in Catalona"));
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

The TypeScript, Python, Go, C#, and R clients have the same methods in the same namespaces, except `deleteUserMemory`, which only Java has. On the bridge each method posts the Bridge Method in the table. On REST it calls the route in the table, or fails with `NotSupportedException` before any request where the hosted API has no route, as the TypeScript client does.

| Namespace | Method | Bridge Method | REST |
| --- | --- | --- | --- |
| client | `connect()` | `setup` | `GET /conversations?limit=1` |
| client | `close()` | none | none |
| client | `clearAllData()` | `clear_all_data` | none: the service has no workspace-wide delete |
| client | `deleteUserMemory(userId)` | not supported | `DELETE /memory?userId=` |
| `shortTerm()` | `addMessage(sessionId, message)` | `add_message` | `POST /conversations/{id}/messages` |
| `shortTerm()` | `getConversation(sessionId[, limit])` | `get_conversation` | `GET /conversations/{id}/messages`, with `?limit=` when given |
| `shortTerm()` | `searchMessages(search)` | `search_messages` | `POST /conversations/{id}/search`, or `POST /messages/search` without a session |
| `shortTerm()` | `listSessions([limit])` | `list_sessions` | `GET /conversations?limit=` |
| `shortTerm()` | `deleteMessage(messageId)` | `delete_message` | not supported |
| `shortTerm()` | `clearSession(sessionId)` | `clear_session` | `DELETE /conversations/{id}` |
| `shortTerm()` | `createConversation(request)` | `create_conversation` | `POST /conversations` |
| `shortTerm()` | `listConversations(request)` | `list_conversations` | `GET /conversations?limit=` |
| `shortTerm()` | `getConversationMetadata(conversationId)` | `get_conversation_metadata` | `GET /conversations/{id}` |
| `shortTerm()` | `deleteConversation(conversationId)` | `clear_session` | `DELETE /conversations/{id}` |
| `shortTerm()` | `getContext(conversationId)` | `get_context` | `GET /conversations/{id}/context` |
| `shortTerm()` | `bulkAddMessages(conversationId, messages)` | `bulk_add_messages` | `POST /conversations/{id}/messages/bulk` |
| `shortTerm()` | `getObservations(conversationId[, limit])` | `get_observations` | `GET /conversations/{id}/observations` |
| `shortTerm()` | `getReflections(conversationId)` | `get_reflections` | `GET /conversations/{id}/reflections` |
| `longTerm()` | `addEntity(entity)` | `add_entity` | `POST /entities` |
| `longTerm()` | `addPreference(preference)` | `add_preference` | not supported |
| `longTerm()` | `addFact(subject, predicate, object)` | `add_fact` | not supported |
| `longTerm()` | `searchEntities(search)` | `search_entities` | `POST /entities/search` |
| `longTerm()` | `searchPreferences(search)` | `search_preferences` | not supported |
| `longTerm()` | `getEntityByName(name)` | `get_entity_by_name` | `GET /entities/by-name` |
| `longTerm()` | `getRelatedEntities(entityId[, type, depth])` | `get_related_entities` | not supported |
| `longTerm()` | `addRelationship(sourceId, targetId, type[, properties])` | `add_relationship` | `POST /relationships` |
| `longTerm()` | `mergeDuplicateEntities(sourceId, targetId[, canonicalName])` | `merge_duplicate_entities` | not supported |
| `longTerm()` | `listEntities([request])` | `list_entities` | `GET /entities` |
| `longTerm()` | `getEntity(entityId)` | `get_entity` | `GET /entities/{id}` |
| `longTerm()` | `updateEntity(entityId, update)` | `update_entity` | not supported: the route is a PUT |
| `longTerm()` | `deleteEntity(entityId)` | `delete_entity` | `DELETE /entities/{id}` |
| `longTerm()` | `setEntityFeedback(entityId, userScore, confirmed)` | `set_entity_feedback` | not supported: the route is a PUT |
| `longTerm()` | `getEntityHistory(entityId)` | `get_entity_history` | `GET /entities/{id}/history` |
| `longTerm()` | `mergeEntities(sourceId, targetId)` | `merge_entities` | `POST /entities/{sourceId}/merge` |
| `longTerm()` | `getEntityGraph()` | `get_entity_graph` | `GET /entities/graph` |
| `reasoning()` | `startTrace(sessionId, task)` | `start_trace` | not supported |
| `reasoning()` | `addStep(traceId, step)` | `add_step` | not supported |
| `reasoning()` | `recordToolCall(stepId, call)` | `record_tool_call` | `POST /reasoning/tool-calls` |
| `reasoning()` | `completeTrace(traceId[, completion])` | `complete_trace` | not supported |
| `reasoning()` | `getTraceWithSteps(traceId)` | `get_trace_with_steps` | not supported |
| `reasoning()` | `listTraces([request])` | `list_traces` | not supported |
| `reasoning()` | `getToolStats([toolName])` | `get_tool_stats` | not supported |
| `reasoning()` | `getSimilarTraces(task[, limit, successOnly])` | `get_similar_traces` | not supported |
| `reasoning()` | `recordStep(conversationId, step)` | `record_step` | `POST /reasoning/steps` |
| `reasoning()` | `listSteps(conversationId)` | `list_steps` | `GET /reasoning/steps?conversation_id=` |
| `reasoning()` | `explainStep(stepId)` | `explain_step` | `GET /reasoning/explain/{stepId}` |
| `reasoning()` | `getTraceByConversation(conversationId)` | `get_trace_by_conversation` | `GET /reasoning/trace/{conversationId}` |
| `reasoning()` | `getEntityProvenance(entityId)` | `get_entity_provenance` | `GET /reasoning/provenance/{entityId}` |
| `query()` | `cypher(cypher[, params])` | `cypher_query` | `POST /query` |
| `auth()` | `listApiKeys(workspaceId)` | `list_api_keys` | `GET /auth/api-keys` |
| `auth()` | `createApiKey(key)` | `create_api_key` | `POST /auth/api-keys` |
| `auth()` | `revokeApiKey(keyId)` | `revoke_api_key` | `DELETE /auth/api-keys/{id}` |
| `auth()` | `revealApiKey(keyId, workspaceId)` | `reveal_api_key` | `GET /auth/api-keys/{id}/reveal` |
| `auth()` | `refreshAccessToken(refreshToken)` | `refresh_access_token` | `POST /auth/refresh` |

REST routes are relative to the base URL, such as `https://memory.neo4jlabs.com/v1`. The `Conversation` handle offers `addMessage`, `addMessages`, `messages` (newest first), `context`, `recordStep`, `trace`, and `delete`, and the `AgentStep` handle offers `recordToolCall` and `explanation`; each calls the method above with the handle's identity.

### Supplying and configuring http transport

The library does not enforce a single HTTP client and allows supplying own's configuration (for example with a desired observability or headers set-up). The supplied client is used as configured, including its executor, proxy,  timeouts, and TLS settings. The last HTTP client setter wins. The memory client never closes injected clients or executors; their lifecycle belongs to the application. The client does not perform any automatic write retries.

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

#### Using a LangChain4j HttpClient

Supply an application-built LangChain4j HTTP client and an executor for its blocking exchanges:

```java
import dev.langchain4j.http.client.HttpClientBuilderLoader;
import java.time.Duration;

var httpClient = HttpClientBuilderLoader.loadHttpClientBuilder()
        .connectTimeout(Duration.ofSeconds(5))
        .readTimeout(Duration.ofSeconds(30))
        .build();
var client = MemoryClient.create(MemoryClientConfiguration.builder()
        .langChain4jHttpClient(httpClient, executor)
        .build());
```

The client is used as configured, including its logging and network settings.  LangChain4j 1.0 or later is required; the application supplies `dev.langchain4j:langchain4j-http-client` and an implementation such as `dev.langchain4j:langchain4j-http-client-jdk`.

LangChain4j discards headers on non-2xx responses. Service exceptions retain the status and body excerpt but have no response headers or content type, and operation events omit `requestId`. Use a Spring client when those diagnostics matter.

#### Bringing your own HTTP transport

To use an HTTP client without a built-in setter, such as OkHttp, Apache  HttpClient, or Vert.x, wrap it in an implementation of `com.neo4jlabs.nams.http.HttpTransport` and pass it to
`MemoryClientConfiguration.Builder.httpTransport(...)`. The `com.neo4jlabs.nams.http` package is the extension point: `HttpTransport`, the `HttpCall` it receives, and the `HttpResult` it returns. `HttpMemoryClient`, in the same package, is the memory client's implementation and not part of the extension point.

The memory client keeps routes, authentication, JSON, failure mapping, and logging; a transport only moves bytes. Each memory request reaches `send(HttpCall)` as a method, an absolute URI, the memory headers, and a body. `uri()` gives the expanded URI; `uriTemplate()` and `uriVariables()` give the route template for clients that tag requests by route. The transport sends the request through the wrapped client and completes the returned future with the response's status, headers, and body bytes.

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

## Blocking helper

`MemoryClient.await(future)` returns a future's value, including null for a successful void operation. `MemoryClient.await(future, Duration)` supplies a timeout for that call.`NAMS_AWAIT_TIMEOUT_SECONDS` configures the default wait in positive whole seconds. It is read once on first use of `await(future)` and defaults to 30 seconds when absent, blank, malformed, nonpositive, or too large. An explicit positive `Duration` bypasses it and supports subsecond waits.

```java
import static com.neo4jlabs.nams.MemoryClient.await;

import java.time.Duration;
import java.util.UUID;
import com.neo4jlabs.nams.MemoryClient;

public final class ReadConversationMessages {
    public static void main(String[] args) {
        var client = MemoryClient.create();
        var conversationId = UUID.fromString(args[0]);

        // Uses NAMS_AWAIT_TIMEOUT_SECONDS, falling back to 30 seconds.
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
The `transport` is `jdk-http`, `spring-rest-client`, `spring-web-client`, `langchain4j-http`, or a custom transport's name, depending on the configured HTTP client. The `json` field is `jackson3` or `jackson2`, depending on the usable codecs on the classpath. 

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

A merge to `main` touching `sdks/java/neo4j-nams/src/main` runs
[Release Java client](../../.github/workflows/java-release.yml), which runs
`mvn release:prepare release:perform` in `sdks/java`. The
[maven-release-plugin](https://maven.apache.org/maven-release/maven-release-plugin/)
reads `<revision>` from `sdks/java/pom.xml`, removes `-SNAPSHOT`, and verifies
the build with Java 17. Starting from `0.1.0-SNAPSHOT`, it commits
`chore(java): release java-v0.1.0` and tags it with the annotated tag
`java-v0.1.0`. It then commits `chore(java): prepare for next development
iteration`, which sets `0.1.1-SNAPSHOT`. All commits are pushed to `main` as
`github-actions[bot]`. Subsequent releases follow the same patch increment
rule. The bot push starts no further workflow runs; `main` must allow the
workflow token to push these commits.

`release:perform` builds the tag with the `release` profile of
`neo4j-nams/pom.xml`, which runs [JReleaser](https://jreleaser.org) to create
the GitHub Release titled `neo4j-nams X.Y.Z`. It is not a prerelease
and attaches five assets:

- `neo4j-nams-X.Y.Z.jar`
- `neo4j-nams-X.Y.Z-sources.jar`
- `neo4j-nams-X.Y.Z-javadoc.jar`
- `neo4j-nams-X.Y.Z.pom` (the flattened POM)
- `SHA256SUMS.sha256` (a `SHA256SUMS` file, checksummed like the others)

Download all the assets into one directory and run
`sha256sum -c SHA256SUMS.sha256` there. Release notes contain one line
`- <subject> (<short sha>)` for each non-merge commit touching `sdks/java`
since the previous `java-v*` tag, excluding the release and bump commits. The
parent `com.neo4jlabs:neo4j-nams-parent` and `com.neo4jlabs:neo4j-nams-conformance`
are never released. Maven Central publication and signing happen outside this
repository.

For a minor or major release, open a pull request setting `<revision>` in
`sdks/java/pom.xml`, for example to `0.2.0-SNAPSHOT` or `1.0.0-SNAPSHOT`.
The next qualifying source merge releases that version. Tests, dependencies,
build configuration, and documentation alone do not trigger a release. To ship
those changes without a source change, run **Release Java client** from the
Actions tab on `main`. A manual run always releases.

The tagged POM holds the released version, so rebuilding version `0.1.0` needs
no extra flags:

```sh
git switch --detach java-v0.1.0
mvn -f sdks/java/pom.xml verify
```

The three jars are under `sdks/java/neo4j-nams/target`; the flattened POM
is `sdks/java/neo4j-nams/target/.flattened-pom.xml`. Hosted integration
tests skip without `MEMORY_ENDPOINT` or `MEMORY_API_KEY`. See
[Recovery](#recovery) for interrupted runs and
[ADR 0027](docs/adr/0027-release-from-the-pom-revision.md) for the version
and publication decisions.

### Recovery

- **Push rejected because someone merged to `main` during the run:** the first
  push failed, so nothing was published. The run triggered by that merge
  releases. If the merge did not touch the source trigger path, rerun
  **Release Java client** on `main`.
- **The release commit is pushed but the run failed later:** a rerun would
  release the next version rather than repair this one. If the tag is missing,
  or `main` still reads a release version instead of a `-SNAPSHOT`, fix that
  with a pull request. Then create the GitHub Release for the existing tag as
  below.
- **JReleaser failed after the push:** the tag and bump are already on GitHub.
  In a separate checkout, build the tag with the release profile:

  ```sh
  git switch --detach java-vX.Y.Z
  JRELEASER_GITHUB_TOKEN=<token> mvn -f sdks/java/pom.xml -B -Prelease package -DskipTests
  ```

  If a partial release was created, delete it on GitHub first.
