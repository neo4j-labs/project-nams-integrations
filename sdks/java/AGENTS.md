# Java client

- **Implement, review, design, or document:** read [Design and implementation](CODING_STANDARDS.md#design-and-implementation).
- **Complete changes, verify hosted behavior, or deliver source:** follow [Verification and delivery](CODING_STANDARDS.md#verification-and-delivery).

The rules for every SDK are in the root [`AGENTS.md`](../../AGENTS.md). Maven
`com.neo4jlabs:neo4j-nams`, package `com.neo4jlabs.nams`. The client and the
conformance server build on Java 17, and the examples on Java 25. Paths below
are from `sdks/java`; paths that start with `.github/` or `contract/` are from
the repository root.

## Commands

From `sdks/java`:

| Check | Command |
|---|---|
| Client and conformance tests, as Client Tests runs them | `mvn -B clean test` |
| Contract tests only | `mvn -B -pl neo4j-nams test-compile surefire:test@default-test -Dtest=PinnedContractTest` |
| Build with Javadoc (doclint), as the `java-conformance` job runs it | `mvn -B verify` |
| E2E: `HostedServiceIT` and `LiveContractIT` (skip without `MEMORY_ENDPOINT` and `MEMORY_API_KEY`) | `mvn -B -ntp -pl neo4j-nams test-compile failsafe:integration-test failsafe:verify` |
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
- `http/Rest*.java` implement the namespaces over REST through
  `http/RestCalls.java` (`get`, `post`, `put`, `delete`), which also maps
  failures and retries. A request or response body is a wire record whose
  components are named as the spec spells the fields.
- `http/Bridge*.java` implement them over the bridge through
  `http/BridgeCalls.java`.
- `exception/`: the exception types, which `README.md` lists under Failures
  and retries.

The TCK conformance server is in `conformance/`
(`conformance/src/main/java/com/neo4jlabs/nams/conformance/BridgeMethods.java`).
Run it as the `java-conformance` job of `.github/workflows/tck-tests.yml` does.

## Adding a method

1. Write the tests that
   [HTTP and failures](CODING_STANDARDS.md#http-and-failures) requires,
   starting with the `PinnedContractTest` case, keyed as
   `contract/coverage.json` names it (`shortTerm().createConversation`).
2. Add the method to the namespace interface, its `Rest*` class and its
   `Bridge*` class. A REST-only method fails on the bridge with
   `bridge.notSupported("<operation>")`, as `deleteUserMemory` does.
3. Java keeps no changelog: record a behaviour change in `README.md`, and add
   the method to its Methods table.
