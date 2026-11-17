# AGENTS.md - project-nams-integrations

Instructions for AI agents when working in this repository. A template or an
SDK with constraints of its own keeps them in its `AGENTS.md`; read it before
you change that template or SDK.

## Public repository

- **Nothing here links to or names the private NAMS repository**: none of its
  documents, file paths, function names, issues or pull requests, in files,
  commit messages or PR descriptions. This repository is meant to be public and
  that one never will be. Name a NAMS release, a setting, an operation or a
  behaviour instead. The one exception is the record of the NAMS commit and PR
  that the pinned spec came from: `contract/nams-source.json`, and the sync
  scripts and bot PR that write it.
- **No internal hostname**, such as the host of the NAMS dev environment. CI
  reads the dev endpoint from the `MEMORY_ENDPOINT` repository variable.

## Source Comments

- Skip obvious comments. Write one only where the WHY is non-obvious: a hidden constraint, a subtle invariant, a workaround for a specific bug. Never restate what well-named code already says.
- Never narrate the current task, incident or fix. Why a change was made belongs in the commit message or the PR, not in the file.
- No future work in a comment: no "a later refactor could ...", no TODO for something nobody has committed to.
- No editorialising a decision you just made ("this exposure is accepted"). State the constraint, not the deliberation.

## Terraform templates

- **Every directory under `terraform/` is a root module for one cloud**, and
  `.github/workflows/terraform.yml` runs `fmt`, `validate`, `tflint` and
  `terraform test` on each. A new directory is picked up without a workflow
  change.
- **The templates follow NAMS, not the other way round.** A setting that a
  self-hosted NAMS deployment requires must be written by every template here,
  or a deployment does not start. A NAMS release that adds one needs a change
  to each template, which then names that release as its minimum.
- **The templates read the same variables where the concept is the same**
  (`name_prefix`, `deployment_size`, `secret_version`, `image_repository`,
  `image_version`, `allowed_database_cidrs`, `oidc_*`).
- **Generated keys and supplied passwords never reach the state.** Generated
  keys are ephemeral values written as write-only secret versions, supplied
  passwords are ephemeral variables, and `for_each` runs over secret names,
  never values. The credential encryption key is written once: a new value
  makes every stored workspace-database password unreadable.

## SDKs

The six SDKs are in `sdks/`. Each has a REST transport for NAMS and a bridge
transport for the TCK, `neo4j-labs/agent-memory-tck`, which you do not change.
The terms are in [`CONTEXT.md`](CONTEXT.md), and the sync design in
[ADR-0001](docs/adr/0001-sync-the-sdks-with-nams-through-a-pinned-spec.md).

- **Read the SDK's `AGENTS.md` before you change that SDK:**
  [TypeScript](sdks/typescript/AGENTS.md), [Python](sdks/python/AGENTS.md),
  [Go](sdks/go/AGENTS.md), [C#](sdks/csharp/AGENTS.md),
  [R](sdks/rlang/AGENTS.md), [Java](sdks/java/AGENTS.md). A path in it that
  starts with `.github/` or `contract/` is from the repository root.
- **Map a `pending` operation, or change `contract/`:** read
  [Contract](contract/README.md): the steps, with an example, and the contract
  files and their checks.
- **Change an error type, or how a REST transport fails or retries:** read
  [Errors and retry](ERRORS.md). The six REST transports fail and retry alike,
  and a new error type goes into all six SDKs.
- **Change the conformance, e2e or release workflow, add an e2e test job, run
  a conformance server or release the SDKs:** read [CI and release](CI.md).
- **A PR that changes a rule updates the file that records it**: this file, an
  SDK's `AGENTS.md`, or a file that one of them links. Their density is not a
  model for source comments.
- **SDK work is a chunk PR**: one PR changes all six SDKs, with one commit per
  SDK.
- **Red first.** For a change on the wire, the first failing test is a
  contract test against the pinned spec: the method's case in the SDK's
  contract test, with the operation's fixture. Watch it fail, then change the
  code. If you have written implementation before a failing test exists, stop
  and start again from a test.
- **Do not edit the pinned spec (`contract/nams-openapi.json`) or
  `contract/nams-source.json` by hand**: the bot PR updates them. A PR that
  changes what an SDK sends updates the coverage manifest.
- **Each REST route maps its fields explicitly**: path, query, body and result,
  each NAMS field named as the pinned spec spells it. NAMS mixes camelCase and
  snake_case (`next_cursor`, `refresh_token`), and no SDK converts case on the
  REST transport. A result reads only the fields that the pinned spec declares.
- **User data passes unchanged** in both directions: `metadata`, `properties`,
  Cypher `params`, `rows` and `stats`, and tool-call `arguments`, `result`,
  `input` and `output`. A route copies these values and never maps the keys
  inside them.
- **A REST-only operation fails with the SDK's `NotSupported` error on the
  bridge transport, before any request.** An operation is REST-only when the
  TCK bridge protocol (`tck/bridge/protocol.md` in the TCK at the commit in
  `.github/tck-ref`) has no bridge method for it. The model is Java's
  `BridgeCalls.notSupported`, which `deleteUserMemory` calls. A PR applies this
  rule to the methods that it maps.
- **The six SDKs have one version.** A feature PR does not change it.
- **A PR adds a changelog entry to each SDK that it changes**, in the file that
  the SDK's `AGENTS.md` names.
- **E2E tests run against the NAMS dev environment.** They read
  `MEMORY_ENDPOINT` and `MEMORY_API_KEY`, skip when either is missing, and
  never fall back to production.
