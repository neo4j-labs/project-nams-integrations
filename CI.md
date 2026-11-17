# CI and release

How the conformance, e2e and release workflows run the six SDKs: read it
before you change one of these workflows, add an e2e test job, run a
conformance server or release the SDKs.

## Conformance

`.github/workflows/tck-tests.yml` runs the TCK Bronze suite against each SDK's
conformance server, with the TCK at the commit in `.github/tck-ref`. The TCK
Pin workflow moves the pin in a PR. To run a conformance server locally,
follow its SDK's job in that workflow, which is named after the SDK's directory
under `sdks/`: `typescript-conformance`, `python-conformance`,
`go-conformance`, `csharp-conformance`, `rlang-conformance` and
`java-conformance`.

## E2E

`.github/workflows/e2e.yml` runs each SDK's e2e tests against the NAMS dev
environment: on a PR that changes the SDK or `contract/`, on a push to `main`
and each night.

Each e2e test job has its own workspace, `sdk-e2e-<job>`, and a workspace key
that the `mint` job creates for the run and the `revoke` job revokes. A test
job never holds the admin key: only `mint` and `revoke` get
`MEMORY_ADMIN_API_KEY`, and they run only the checkout and
`.github/scripts/e2e-workspace.js`. Wire a new test job as
`.github/scripts/e2e-workspace.test.js` checks.

## Release

A version PR sets the one version of the six SDKs with
`node .github/scripts/release-version.js set X.Y.Z`, before the `vX.Y.Z` tag.
`.github/workflows/release.yml` checks it, then publishes all six. It stops
when the coverage manifest maps an operation that production does not serve.
