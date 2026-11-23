# Go SDK

- **Invoke the `go-guidelines` skill before you write or review Go, and check
  your diff against it before you commit.**

The rules for every SDK are in [`sdks/AGENTS.md`](../AGENTS.md).

Module `github.com/neo4j-labs/project-nams-integrations/sdks/go`, package
`nams`. The module has no version file: the Release workflow tags it. Its `go`
directive is the Go version that CI uses: keep new code and dependencies within
it.

CI: `go-tests` in Client Tests, `go-conformance` in TCK Tests, and `go` and
`go-ontology` in E2E.

## Public API

- **Every method that calls NAMS takes a `context.Context` first.** Cancelling it stops a
  request and the wait before a retry.
- **A REST failure is a `*TransportError` or, for 401 and 403, an
  `*AuthenticationError`**, matched with `errors.As`. Its kind is matched with
  `errors.Is` against the SDK's sentinel for the status; `invalid_limit` also
  matches the 400 sentinel. Any other status, 404 included, matches no kind.
  `*ConnectionError` and `*NotSupportedError` are the other failures, and
  `*ValidationError` is the SDK's own check, before any request.
- **The retry options are `WithMaxRetries` and `WithMaxRetryWait`.** The
  workspace option is `WithWorkspaceID`.

## Tests

- **A test behind a build tag runs only in a job that sets the tag.** The E2E
  job sets `e2e`, and runs only the tests named `TestE2E…`.
- **Only tests import the OpenAPI validator.**
- **The ontology pending-type e2e test runs only in `go-ontology`**, which
  resets the workspace's ontology; the other e2e jobs skip it.

The changelog is the SDK's, under `[Unreleased]`.
