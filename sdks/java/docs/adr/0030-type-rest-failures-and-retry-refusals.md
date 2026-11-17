---
status: accepted
---

# Type REST failures and retry requests NAMS refused before acting

> Supersedes, for the REST transport, [ADR 0006](0006-use-client-owned-exceptions.md)'s decision against
> status-specific subclasses, and the decision against automatic retries that
> [ADR 0005](0005-use-jdk-http-without-a-transport-extension.md) made and
> [ADR 0024](0024-reuse-application-http-clients.md) kept. The bridge transport keeps both earlier decisions.

> Refined by [ADR 0033](0033-make-client-exceptions-serializable.md): the client exceptions are serializable.

> Amended by [ADR 0031](0031-send-put-through-the-transport-seam.md): the REST transport sends PUT, which rule 2
> retries as it does GET and DELETE.

NAMS gives its failure statuses stable meanings, shared by the other SDKs in this repository: a 403 is a valid key
that may not do something, a 409 a conflict with current state, a 424 a failure of the workspace's own database, and a
409 `database_busy`, a 429 `rate_limited`, or a 503 `writes_paused` or `user_partition_not_ready` with a
`Retry-After` header a refusal made before NAMS acted. The REST client therefore maps statuses to subclasses of
`MemoryServiceException`: `AuthenticationException` (401), `ForbiddenException` (403, an `AuthenticationException`),
`BadRequestException` (400), `InvalidLimitException` (400 `invalid_limit`, a `BadRequestException`),
`ConflictException` (409), `UnprocessableEntityException` (422), `ExternalDatabaseException` (424),
`RateLimitException` (429) and `ServiceUnavailableException` (503). Any other status, 404 included, stays a
`MemoryServiceException`, so `instanceof MemoryServiceException` and `statusCode()` checks keep working.
`MemoryServiceException` becomes sealed rather than final, so callers can match the subclasses but the hierarchy stays
client-owned. Each REST failure also stores the NAMS error code, the `Retry-After` delay when it is given in seconds,
and for `invalid_limit` the largest limit the service accepts, as nullable fields with `Optional` views
([ADR 0012](0012-store-nullable-domain-state-directly.md)). An HTTP-date `Retry-After` counts as absent. A REST
failure's message reads `<operation> failed: HTTP <status>: <code>: <text>`, as in the other SDKs, leaving out the
code and text when the body has neither; a bridge failure's stays `<operation> failed with HTTP <status>`. Operation
events name the subclass as `errorType` and, as before, never the message.

The REST client sends a request again, at most `maxRetries` times (default 2; 0 turns retry off), in two cases:

1. NAMS refused it before acting: one of the refusals above with `Retry-After` in seconds. The client waits that
   long, unless it is longer than `maxRetryWait` (default 120 seconds), in which case the operation fails at once with
   the refusal. This applies to POST too: ADR 0005 declined retries because a lost response leaves a write's outcome
   unknown, and a refusal is a response saying the write was not done.
2. A GET, PUT or DELETE failed in the transport with an I/O error or a timeout, found as an `IOException` or
   `TimeoutException` in the cause chain. Its outcome is unknown, but sending it again does no harm. The client waits
   0.5 seconds, then 1 second. A POST is never sent again after such a failure.

Nothing else is retried: not a 5xx, not a 429 with another code, and not a refusal without `Retry-After`. Retry lives
in the REST calls, not in `JsonExchange`, which the bridge shares; a custom `HttpTransport` still performs no retries,
and the `await` helpers still retry nothing ([ADR 0018](0018-bound-waits-without-mutating-futures.md)). Waits are
scheduled without holding a thread. Cancelling an operation's future stops any wait and further attempts; an
operation that adds a stage after its REST call passes the cancel down to that call. Cancelling never aborts an
exchange already in flight, as ADR 0024 leaves transport cancellation best effort. One operation event covers every
attempt.

The `await` default rises from 30 to 300 seconds, so that two of the longest default waits fit inside it;
`NAMS_AWAIT_TIMEOUT_SECONDS` still overrides it. This refines ADR 0018's fallback.
