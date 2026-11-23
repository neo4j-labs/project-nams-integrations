# Java client

- **Invoke the `java-guidelines` skill before you write or review Java, and
  check your diff against it before you commit.**
- **Implement, review, design, or document:** read [Design and implementation](CODING_STANDARDS.md#design-and-implementation).
- **Complete changes, verify hosted behavior, or deliver source:** follow [Verification and delivery](CODING_STANDARDS.md#verification-and-delivery).

The rules for every SDK are in [`sdks/AGENTS.md`](../AGENTS.md).

Maven `com.neo4jlabs:neo4j-nams`, package `com.neo4jlabs.nams`. The client and
the conformance server build on Java 17, and the examples on Java 25: keep the
client and the conformance server within Java 17.

## CI

`java-tests` and `java-examples` in Client Tests, `java-conformance` in TCK
Tests, and `java` and `java-ontology` in E2E.

- **`java-tests` does not build the Javadoc; `java-conformance` does, with
  doclint.** A Javadoc error fails only that job.
- **A test class whose name ends in `IT` runs only in the E2E job.**
- **The pending-type workflow of `HostedServiceIT` runs only in
  `java-ontology`**, which resets the workspace's ontology; the other e2e jobs
  skip it.

## Errors

- **The REST kinds subclass the sealed `MemoryServiceException`.** A 404, a
  500 and every bridge failure are a plain `MemoryServiceException`. Its
  `code()` and `retryAfter()` carry the NAMS code and the retry delay.
- **The client options are `maxRetries` and `maxRetryWait`.** The workspace option is
  `workspaceId`, and the token provider option `tokenProvider`.

The changelog is the SDK's, under `[Unreleased]`.
