# Java client

- **Implement, review, design, or document:** read [Design and implementation](CODING_STANDARDS.md#design-and-implementation).
- **Complete changes, verify hosted behavior, or deliver source:** follow [Verification and delivery](CODING_STANDARDS.md#verification-and-delivery).

The rules for every SDK are in the root [`AGENTS.md`](../../AGENTS.md). Maven
`com.neo4jlabs:neo4j-nams`, package `com.neo4jlabs.nams`. The client and the
conformance server build on Java 17, and the examples on Java 25. Paths below
are from `sdks/java`.

## Commands

From `sdks/java`:

| Check | Command |
|---|---|
| Client and conformance tests, as Client Tests runs them | `mvn -B clean test` |
| Contract tests only | `mvn -B -pl neo4j-nams test-compile surefire:test@default-test -Dtest=PinnedContractTest` |
| Build with Javadoc (doclint), as the `java-conformance` job runs it | `mvn -B verify` |
| E2E: `HostedServiceIT` and `LiveContractIT` | `mvn -B -ntp -pl neo4j-nams test-compile failsafe:integration-test failsafe:verify` |
| Examples (Java 25) | `mvn -B -Pexamples clean test` |

CI runs no linter. Without Java installed, run each command in a Maven image,
Temurin 25 for the examples:

```sh
docker run --rm -v "$PWD":"$PWD" -w "$PWD/sdks/java" -v nams-m2:/root/.m2 maven:3.9-eclipse-temurin-17 <command>
```

## Files

In `neo4j-nams/src/main/java/com/neo4jlabs/nams/`:

- `MemoryClient.java`: the client, with `shortTerm()`, `longTerm()`,
  `reasoning()`, `query()` and `auth()`. Each namespace is an interface in its
  package: `conversation`, `entity`, `reasoning`, `query`, `auth`.
- `http/Rest*.java` implement the namespaces over the REST transport through
  `http/RestCalls.java` (`get`, `post`, `put`, `delete`), which also maps
  failures and retries. A request or response body is a wire record whose
  components are named as the pinned spec spells the fields.
- `http/Bridge*.java` implement them over the bridge transport through
  `http/BridgeCalls.java`.
- `exception/`: the error types, which `README.md` lists under Failures and
  retries, with the client options `maxRetries` and `maxRetryWait`.

The conformance server is in `conformance/`
(`conformance/src/main/java/com/neo4jlabs/nams/conformance/BridgeMethods.java`).
Java keeps no changelog file, so a changelog entry is a note of the behaviour
change in `README.md`; a design decision also gets an ADR in `docs/adr/`.

## Adding a method

1. Write the tests that
   [HTTP and failures](CODING_STANDARDS.md#http-and-failures) requires,
   starting with the `PinnedContractTest` case, keyed as the coverage manifest
   names it.
2. Add the method to the namespace interface, its `Rest*` class and its
   `Bridge*` class. A REST-only method fails on the bridge transport with
   `bridge.notSupported("<operation>")`, as `deleteUserMemory` does in
   `http/BridgeMemoryClient.java`.
3. Add a changelog entry, and the method to the Methods table in `README.md`.

Example: the `PinnedContractTest` case of `shortTerm().createConversation`,

```java
Map.entry("shortTerm().createConversation", Case.of(
        c -> c.shortTerm().createConversation(new CreateConversation("alice", SENT_METADATA)),
        r -> {
            Conversation conv = as(r);
            assertThat(conv.id()).isEqualTo(CONV);
            assertThat(conv.userId()).contains("alice");
            assertThat(conv.metadata()).isEqualTo(RETURNED_METADATA);
        }).sent(body -> assertThat(JSON.convertValue(body.get("metadata"), Map.class)).isEqualTo(SENT_METADATA))),
```

and the method in `http/RestShortTermMemory.java`, which sends it:

```java
var body = new CreateConversationRequest(
        request.userId(), request.metadata().isEmpty() ? null : request.metadata());
return rest.post("createConversation", "/conversations", Map.of(), body,
        ConversationResponse.class, this::conversation);
```

`http/BridgeShortTermMemory.java` sends the bridge method `create_conversation`
with the same request record.
