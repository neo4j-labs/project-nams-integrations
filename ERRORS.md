# Errors and retry

The error type for each REST failure, its message, and when the REST transport
retries, in all six SDKs: read it before you change an error type or how a
REST transport fails or retries.

Each SDK's `AGENTS.md` says where its error types and client options are.

- **A REST failure has the SDK's error type for its status:** 400, 400
  `invalid_limit` (with the service's `max`), 401, 403 (a subtype of the 401
  type), 409, 422, 424, 429 and 503. Other statuses keep the error type that
  the SDK's `AGENTS.md` lists. Each carries the status and the body. The SDK's
  base REST error type, and each type under it, also carries the NAMS code
  (the body's `code`, else its `error`) and the retry delay (`Retry-After` in
  seconds; an HTTP date counts as absent).
- **The message reads `<method> failed: HTTP <status>: <code>: <text>`**,
  leaving out the code and text when the body has neither. `connect()` and the
  bridge transport keep their own messages.
- **The REST transport retries at most `maxRetries` times** (default 2; 0
  turns it off):
  - a refusal that carries `Retry-After`, for any HTTP method: 409
    `database_busy`, 429 `rate_limited`, 503 `writes_paused` or
    `user_partition_not_ready`. It waits the `Retry-After` delay; a delay above
    `maxRetryWait` (default 120 seconds) fails the call at once. The code and
    the header are checked together;
  - an unknown outcome (a timeout or a lost connection) on GET, PUT or DELETE
    only, after 0.5 seconds and then 1 second. A POST is never sent again
    after one;
  - nothing else: no 5xx, no 429 with another code, no refusal without
    `Retry-After`.

  Cancelling a call stops the wait and any further attempt. The bridge
  transport never retries.
