---
status: accepted
---

# Enforce code conventions at build time

The Java client follows [Google Java Style](https://google.github.io/styleguide/javaguide.html) with its section 4 (formatting) replaced by the output of palantir-java-format, and takes [Effective Java](https://www.oreilly.com/library/view/effective-java/9780134686097/) as the reference for design. The build enforces this guide. Code is fixed rather than suppressed; the only suppression is `@SuppressWarnings("ArrayRecordComponent")` on the two transport records, `HttpResult` and `HttpCall.ByteArrayBody`, whose array components are the byte payloads of the transport seam of [ADR 0024](0024-reuse-application-http-clients.md) (Effective Java Item 50 applies to every other record).

The rules cover the client's `main` and `test` sources. `conformance` and `examples` are excluded.

## Decisions

- **Formatting.** Spotless runs palantir-java-format. A local build formats the sources before it compiles; a build with `CI=true` only checks and fails on a difference. The existing sources were reformatted once, in a single commit, so the check starts clean.
- **Compiler gate.** The client always compiles with `-Xlint:all -Werror` and Error Prone with its default checks, on every JDK, with no profile and no way to switch it off. The JDK 17 `java-tests` job is the enforcing gate, and the JDK 25 `java-examples` job compiles the client under the same arguments. A newer javac version that adds `-Xlint:all` categories can therefore fail that build until the code is fixed.
- **Checkstyle.** The configuration in `neo4j-nams/config/checkstyle.xml` is the Google configuration trimmed: its layout checks are removed because the formatter owns layout, `IllegalCatch` is added for `Exception` and `Throwable`, naming follows the guide's camelCase, and Javadoc is required on public and protected members in `main`, except on constructors. Tests are exempt from the Javadoc checks. Checkstyle's `SuppressWarnings` check rejects every `@SuppressWarnings` other than `ArrayRecordComponent`; inline suppression comments and external suppression files are not enabled; `TODO` comments are rejected. A variable whose initializer must run before the statements that follow it is declared `final`, which `VariableDeclarationUsageDistance` skips by default; any other variable is declared next to its first use.
- **ArchUnit.** The rules live in `com.neo4jlabs.nams.architecture`, in six test classes with 18 rules; each rule's `because` text names its ADR.

  | Rule family | Rules | ADRs |
  | --- | --- | --- |
  | Exceptions | public failures belong to the client hierarchy; no checked exceptions in public signatures | [0001](0001-completablefuture-for-java-client.md), [0006](0006-use-client-owned-exceptions.md), [0030](0030-type-rest-failures-and-retry-refusals.md) |
  | Immutability | classes final or sealed; fields final; no setters; no mutable collectors | [0006](0006-use-client-owned-exceptions.md), [0012](0012-store-nullable-domain-state-directly.md), [0015](0015-distinguish-missing-read-results-from-empty-memory.md), [0030](0030-type-rest-failures-and-retry-refusals.md) |
  | Optional dependencies | frameworks only in adapters; no Jackson outside `http`; only the shared Jackson annotations outside the codecs; each codec binds one Jackson major | [0003](0003-optional-internal-json-adapters.md), [0012](0012-store-nullable-domain-state-directly.md), [0024](0024-reuse-application-http-clients.md), [0025](0025-select-jackson-major-at-runtime.md), [0031](0031-send-put-through-the-transport-seam.md) |
  | Optional usage | no `Optional` fields, parameters or `get()`; a record's view is `getX()` | [0012](0012-store-nullable-domain-state-directly.md) |
  | Package layout | capability packages follow the dependency matrix; public signatures do not expose internal types; every class is under the client package | [0022](0022-organize-packages-around-memory-operations.md), [0024](0024-reuse-application-http-clients.md), [0029](0029-group-operations-into-the-namespaces-of-the-other-sdks.md) |
  | Test naming | test classes end in `Test` or `IT` | none |

  The rules run from plain JUnit tests that use the ArchUnit core library only. ArchUnit's JUnit 5 engine ran no tests under Surefire, and leaving it out keeps `@ArchTest` rules, which would be skipped silently, from compiling.
- **Wire records.** The wire records of the `http` package carry `@JsonProperty` from `com.fasterxml.jackson.annotation`, the annotations package that both Jackson majors share, and their components are camelCase. `WireNamesTest` checks that each `@JsonProperty` value is the snake_case of its record component and fails if it checked no component; the Bridge, REST and contract tests pin the actual wire names, and they, not `WireNamesTest`, catch an annotation omitted from a record. This refines [ADR 0003](0003-optional-internal-json-adapters.md) and [ADR 0025](0025-select-jackson-major-at-runtime.md); everything outside `http` stays Jackson-free, and each codec still binds one Jackson major.
- **Pins.** Error Prone and Checkstyle are held at their last releases that run on JDK 17, because the build stays on JDK 17 for the minimum Java version of the frameworks the client supports (`README.md`). They are upgraded when the build JDK moves to 21. The versions live in `neo4j-nams/pom.xml`. The module sets `release` 17 itself for both the compiler and Javadoc, so the output is Java 17 bytecode on any build JDK, and `ClassFileVersionTest` fails if a compiled class is not. Error Prone needs the JDK access flags in `.mvn/jvm.config`.

## Considered options

- **Open Java Format**, rejected: its Maven plugin needs Java 21.
- **google-java-format**, rejected: its current release needs Java 21, and its 2-space, 100-column style would change every line.
- **Eclipse JDT formatter**, rejected: it keeps the authors' line breaks, and its configuration would need maintaining.
- **SpotBugs**, rejected: on this code its findings were noise or conflicted with the design, and it cannot enforce `@Override`.
- **A ratchet** that checks only changed lines instead of a one-time reformat, rejected: the tree would stay inconsistent and the check would depend on the diff base.
- **A warnings-only tier**, rejected: warnings that do not fail the build accumulate.

## Consequences

- `.mvn/jvm.config` holds the `--add-exports` and `--add-opens` flags that Error Prone needs from `jdk.compiler`.
- CI needs no workflow change: `java-tests` runs `mvn clean test` with `CI=true` on JDK 17, which checks formatting and runs the compiler gate, Checkstyle and the architecture rules.
- Nullness annotations (JSpecify with NullAway) remain a possible separate decision.
