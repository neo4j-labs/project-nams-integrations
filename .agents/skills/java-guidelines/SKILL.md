---
name: java-guidelines
description: The Java client's rules beyond what its build enforces, mined from review findings. Use when writing or reviewing Java code.
---

# Java guidelines

- **Writing:** after each change, run the client test command in
  [`CODING_STANDARDS.md`](../../../sdks/java/CODING_STANDARDS.md#verification-and-delivery) until it is green. It
  applies Spotless first (under `CI=true` it only checks), then fails on javac and Error Prone warnings, Checkstyle
  and the ArchUnit rules. Fix each finding as [When the build fails](#when-the-build-fails) shows.
- **Reviewing:** run the same command, and spend findings on the rules below; the command covers the rest.

Where these rules are silent, follow Google Java Style and Effective Java
([ADR 0032](../../../sdks/java/docs/adr/0032-enforce-code-conventions-at-build-time.md)). The ADRs that
`CODING_STANDARDS.md` routes to outrank these rules.

## Tests

- **Prove every check goes red.** Run a new test, ArchUnit rule or guard once against the unfixed code or a seeded
  violation, and see it fail.
- A test that scans for its subjects (an ArchUnit import, reflection, a file walk) covers a new type with no change to
  the test, and asserts it found some: `assertThat(checked).isPositive()`, or `contains` a known member.
- Drive hardening through a public seam (a transport that fails, a cause that throws), with no test-only hooks in
  `main`.
- Carry the result type through a fixture (`Case<T>`). A fixture typed `Object` ends in a cast at every case.
- Assert the whole value (`isEqualTo(Map.of(...))`), through both codecs when JSON is involved.
- Put a helper that a second test needs in `testsupport`, visible enough to call.

## When the build fails

Fix the code. These are the fixes this code base uses:

- **Ignored future:** assign it to a variable named `unused…` (`var unusedForwarding = operation.whenComplete(...)`).
  Error Prone's `UnusedVariable` accepts that prefix and flags any other name.
- **Unchecked cast:** cast through the class (`type.cast(value)`, `.map(element::cast)`), or copy into a typed
  collection.
- **`VariableDeclarationUsageDistance`:** move the declaration to its first use. Declare it `final` when its initializer
  must run before the statements in between; extract a helper when the method is simply long.
- **`IllegalCatch`:** catch the specific type, or `RuntimeException`. In tests, use AssertJ's `catchThrowable`.
- **`ArrayRecordComponent`:** hold a `List`. The suppression belongs only to the transport-seam records `HttpResult` and
  `HttpCall.ByteArrayBody`; Checkstyle accepts it anywhere.

## Futures

- A callback that completes a future (`whenComplete`, `handle`, a task handed to an executor) catches
  `RuntimeException` and completes that future exceptionally, so a throw inside it fails the operation instead of
  leaving it pending.

## Collections and serialization

- Copy into a `LinkedHashMap`, entry by entry, when values can be null or order matters. `Map.copyOf` and
  `List.copyOf` throw on null, and `Map.copyOf` drops order.
- Declare every field of a `Serializable` class (each exception, `ResponseDiagnostics`) with a serializable type:
  store a `LinkedHashMap`, return `Collections.unmodifiableMap(field)`. The JDK 17 build accepts a `Map` field; the
  JDK 25 CI job rejects it.

## Wire records

- Give a component whose JSON name differs from its own `@JsonProperty("snake_name")` from
  `com.fasterxml.jackson.annotation`, and pin that JSON name in a Bridge, REST or contract test with a fixture field
  and an assertion. `WireNamesTest` checks only the annotations that exist, so a missing one passes it.

## Javadoc

Checkstyle checks that Javadoc exists and its form. These rules cover what it says.

- State the contract the signature hides: what absence returns (empty or null), equality, defaults, and whether the
  call performs I/O. Check each claim against the code.
- Name domain concepts by their [glossary](../../../sdks/java/GLOSSARY.md) term, capitalised (Conversation, Agent
  Step, Conversation Trace), and leave its _Avoid_ words out.

## Layout the formatter leaves alone

- Wrap Javadoc at the code's 120 columns; `formatJavadoc` is off.
- Close a record header without blank lines between its components.
- Import a type instead of writing its qualified name.

## Architecture rules

- Check a rule's `because` and its ADR or Effective Java citation against the source; claim only what the build
  guarantees.
- Name classes by class literal, combine paired rules with `CompositeArchRule`, and scope naming rules to top-level
  classes so `@Nested` classes pass.
