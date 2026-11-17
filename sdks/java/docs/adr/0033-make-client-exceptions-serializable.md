---
status: accepted
---

# Make client exceptions serializable

`Throwable` is `Serializable`, so every client exception is serializable whether or not it says so, and `-Xlint:serial` reports each one that lacks a `serialVersionUID`. Every exception of the client therefore declares `serialVersionUID = 1L` and uses default serialization. `ResponseDiagnostics`, which a `MemoryServiceException` carries, is `Serializable` as well, so a failure round-trips with its operation, status, content type, headers and body excerpt.

Before 1.0 the serialized form may change in a minor release, as [ADR 0012](0012-store-nullable-domain-state-directly.md) accepts for other breaks; the `serialVersionUID` stays `1L` and a stream from an older release may fail to read.

`ExceptionSerializationTest` discovers every `Throwable` subclass of the client and round-trips it, so a new exception is covered without a change to the test.

This refines [ADR 0006](0006-use-client-owned-exceptions.md) and [ADR 0030](0030-type-rest-failures-and-retry-refusals.md), whose hierarchy it applies to.

## Considered options

- **Declare serialization unsupported** and exclude `-Xlint:serial` from the compiler gate of [ADR 0032](0032-enforce-code-conventions-at-build-time.md), rejected: exceptions cross process boundaries in applications that serialize them, and a lint exclusion would hide the same gap in any new type.
