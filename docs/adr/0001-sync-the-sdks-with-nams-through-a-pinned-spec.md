---
status: accepted
---

# Sync the SDKs with NAMS through a pinned spec

The six SDKs are written by hand, and the NAMS API keeps changing. We keep the
SDKs in sync through the pinned spec, a copy of the NAMS OpenAPI spec in this
repository that a job in NAMS CI updates with a bot PR, and through the
coverage manifest, which CI enforces.

## Constraints

- The NAMS spec is generated, with `make generate-openapi`, from the swag
  annotations of the NAMS services. It has no `operationId`, so an operation is
  `METHOD /path`, with the path as the spec writes it.
- The `development` branch deploys to the NAMS dev environment, which the SDK
  e2e tests run against. Production runs a NAMS release, which can be older, so
  the pinned spec can have operations that production does not have.
- This repository is public. The generated spec names the host of the
  environment that generated it, so the pinned spec names the production host
  in its place (`.github/scripts/pin-spec.js`).
- NAMS CI cannot write to this repository with its own workflow token. It uses
  a token of the `nams-sdk-sync` GitHub App, which can write to this repository
  only.

## Design

1. **NAMS PR.** NAMS CI generates the spec on the PR and on its base branch,
   and reports breaking changes in the PR summary. It does not fail the PR.
2. **Merge to `development`.** On each push to `development`, NAMS CI runs
   `make generate-openapi` and compares the result with the pinned spec. When
   they differ, it opens a bot PR in this repository. The bot PR:
   - updates the pinned spec, `contract/nams-openapi.json` (OpenAPI 3.0.x), and
     records the NAMS commit and PR in `contract/nams-source.json`;
   - adds each new operation to the coverage manifest, `contract/coverage.json`,
     as `pending`;
   - lists the added, changed and removed operations in its description;
   - closes any older open bot PR, because the newest one has all its changes.
3. **Bot PR CI.** Each SDK's contract tests validate its requests and fixture
   responses against the pinned spec, so a changed or removed operation fails
   them, and a person fixes the SDKs in the bot PR. A new operation is
   `pending` and does not fail CI. The coverage check
   (`.github/scripts/check-coverage.js`) fails when the manifest and the pinned
   spec disagree, and reports the `pending` operations in the job summary. It
   does not read SDK source: the contract tests tie each mapped method to its
   operation.
4. **SDK work.** When a bot PR merges into `main`, the Claude workflow
   (`.github/workflows/claude.yml`) runs Claude Code on Amazon Bedrock. Claude
   maps the operations that the bot PR added as `pending`, in all six SDKs,
   with a failing contract test first, and the job opens one chunk PR that
   links the bot PR and the NAMS PR. A person reviews and merges it.
5. **Fixes.** A comment with `@claude` on a PR's conversation, from someone
   with write access, starts Claude on that PR's branch, and Claude pushes to
   it. A person fixes a bot PR.

The workflow authenticates to Bedrock with GitHub OIDC: an IAM role that may
only invoke models, and that trusts only this workflow file on `main`, in the
`claude` environment, for this repository's ID. A push to `main`, a comment
and a dispatch from `main` run on `main`; a review comment runs on the PR's
merge ref, so the role refuses it, and `@claude` works only in the
conversation. The `nams-sdk-sync` App token pushes Claude's commits, because
CI does not start on a push made with the workflow token.

Every PR that changes what an SDK sends updates the coverage manifest.

**Release gate.** A release starts when a version tag is pushed. The release
workflow gets `https://memory.neo4jlabs.com/openapi.json` and stops when an SDK
maps an operation that production does not have. Production serves Swagger 2.0
until a NAMS release publishes OpenAPI 3, so the gate reads both formats. The
release notes state the NAMS version from `/v1/version`, because the
`info.version` of the served spec can be stale.

## Considered options

- **Polling NAMS on a schedule.** A scheduled job in this repository would see
  a NAMS change only after the next run, and only as a spec, without the NAMS
  commit and PR that made it. It would also run when nothing changed. The job in
  NAMS CI runs once for each merge, and it knows the commit and the PR.
- **Generated clients.** The SDKs have public APIs, framework integrations and
  a bridge transport for the TCK that a generator does not produce. The spec has
  no `operationId` and mixes naming styles, so generated names would be poor and
  could change with each spec. The contract tests check the hand-written code
  against the spec instead.
- **A bot issue instead of a bot PR.** An issue does not change the pinned spec,
  so CI keeps testing the SDKs against the old spec, and a changed operation
  fails nowhere until someone acts on the issue. A bot PR runs the contract tests
  against the new spec at once.
- **Claude in the bot PR.** Claude would map the new operations in the bot PR
  itself, before its merge. A bot PR whose changed operations fail CI needs a
  person, and Claude's work would mix with that fix. Mapping after the merge
  gives each its own PR, and a bot PR merges as soon as CI passes.
- **An API key for Claude.** A long-lived Anthropic key in the repository's
  secrets would outlive every run. The Bedrock role gives each run credentials
  that last an hour, and only this workflow on `main` can get them.
