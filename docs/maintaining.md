# Maintaining project-nams-integrations

This page describes how the repository is maintained: the contract that the
SDKs are checked against, how they are tested, documented and released, and the
workflows that keep them in sync with NAMS.

## Contract

The [`contract/`](../contract) directory holds what the SDKs are checked against.
The terms are in [`CONTEXT.md`](../CONTEXT.md), and the design is in
[ADR-0001](adr/0001-sync-the-sdks-with-nams-through-a-pinned-spec.md).

| File | What it is |
|---|---|
| `nams-openapi.json` | The pinned spec: the NAMS OpenAPI 3.0.x spec, from `make generate-openapi` in NAMS, with the production host in place of the host that generated it. [`pin-spec.js`](../.github/scripts/pin-spec.js) writes it. |
| `nams-source.json` | The NAMS commit and PR that the pinned spec came from, its `info.version`, and its SHA-256. It has no `pullRequest` when the commit is a push to NAMS `development` that no PR made. |
| `coverage.json` | The coverage manifest. For each operation of the pinned spec, keyed `METHOD /path`, either `{"excluded": "<reason>"}`, or the SDK method that sends it in each language (`typescript`, `python`, `go`, `csharp`, `r`, `java`), or `"pending"`. |

A method is named as a caller writes it, from the client: `shortTerm.listConversations`
(TypeScript), `short_term.list_conversations` (Python), `ShortTerm.ListConversations`
(Go), `ShortTerm.ListConversationsAsync` (C#), `short_term$list_conversations` (R)
and `shortTerm().listConversations` (Java).

Every PR that changes what an SDK sends updates `coverage.json`. The
[Contract](../.github/workflows/contract.yml) workflow runs
[`check-coverage.js`](../.github/scripts/check-coverage.js) on every PR and push to
`main`. It fails when an operation of the pinned spec has no entry, an entry
names an operation that the spec does not have, an entry has a missing or
unknown language, an `excluded` entry has no reason, the spec is not OpenAPI
3.0.x, `nams-source.json` does not match the spec, or `coverage.json` is not
sorted in its canonical form (`JSON.stringify(manifest, null, 2)` with sorted
operations and the languages in the order above). It does not fail on
`pending`: it writes the mapped and pending counts of each language and the
pending operations to the job summary.

The NAMS sync job runs [`sync-spec.js`](../.github/scripts/sync-spec.js) at the
root of a checkout of `main`:

```sh
node .github/scripts/sync-spec.js <generated-spec.json> --commit <NAMS sha> [--pr <number>] --body <path>
```

When the generated spec, with the production host, has the SHA-256 in
`nams-source.json`, it changes nothing and writes no `--body`. Otherwise it
pins the spec, adds each new operation to `coverage.json` as `pending`, and
removes each removed operation that no language maps. A removed operation that
a language still maps stays, so the coverage check fails until a person removes
it from the SDKs. It writes the bot PR description to `--body`: the NAMS commit
and PR, and the added, changed and removed operations. An operation has changed
when its parameters, request body, responses or security differ, with every
`$ref` inlined; a change to a description, summary, title or example alone does
not count.

## Contract tests

Each SDK checks its REST transport against the pinned spec with a test-only
OpenAPI validator: vitest with `openapi-backend` (TypeScript), pytest with
`openapi-core` (Python), `kin-openapi` (Go), xUnit with `NSwag.Core` (C#),
testthat with `jsonvalidate` and `webfakes` (R), and JUnit with
`swagger-request-validator` and WireMock (Java). None of them is a dependency
of a published package.

For each method that `coverage.json` maps for its language, the SDK has one
contract test. The test calls the method through the REST transport against a
local stub, which captures the request and replies with the operation's
fixture from [`contract/fixtures/`](../contract/fixtures), one file per mapped
operation and shared by the six SDKs. The test then checks that:

- the request is the operation that `coverage.json` names, and matches the
  pinned spec: path, query parameters (an undeclared one fails), the
  `Authorization` header, and the body;
- the fixture matches the spec's schema for its status;
- the SDK maps the fixture into its result.

An object schema that lists properties and sets no `additionalProperties` is
read as closed, because NAMS decodes request bodies strictly. Another test in
each SDK fails when a mapped method has no contract test, so the manifest and
the tests cannot drift. `node --test 'contract/*.test.js'`, which the Contract
workflow runs, checks each fixture against the spec, with no dependencies.

A request or response that does not match the spec today is a known gap that
a later PR fixes. Its test is an expected failure that names the plan item:
`it.fails` in vitest, `xfail(strict=True)` in pytest, and `expectGap`,
`Gap.Expect`, `expect_gap` and `Gap.expect` in Go, C#, R and Java. An expected
failure that passes fails the build, so the PR that fixes the gap removes the
marker.

Every workflow that runs SDK tests also runs when `contract/` changes, so a
bot PR that changes only the pinned spec runs the contract tests of all six
SDKs.

## Releasing

All six SDKs are released together, at one version, from a `vX.Y.Z` tag on
`main`. The first shared version is 1.0.0, published only for Go and Java.

1. Open a PR that sets the version in every package, and merge it:

   ```sh
   node .github/scripts/release-version.js set X.Y.Z
   ```

   It writes `package.json`, `package-lock.json` and `src/version.ts` of the
   TypeScript SDK, `package.json` and `package-lock.json` of the provider,
   with its peer range `~X.Y.0` on `@neo4j-labs/nams`, `pyproject.toml` and
   `__init__.py` of the Python SDK, `Neo4j.Nams.csproj`, the R `DESCRIPTION`
   and the Java `revision`. Go has no version file: its tag is its version.
   It also turns the unreleased heading of each changelog into the version's:
   `## [X.Y.Z] - YYYY-MM-DD`, with today's date, under a new empty
   `## [Unreleased]` in the `CHANGELOG.md` of TypeScript, Python, Go, C# and
   Java, `## X.Y.Z - YYYY-MM-DD` under a new `## Unreleased` in the provider's,
   and `# neo4j.nams X.Y.Z` in the R `NEWS.md`, whose
   `# neo4j.nams (development version)` heading the next R change adds back.
   It refuses a changelog that has no unreleased heading or already has one
   for X.Y.Z.
2. Rehearse the release: run the [Release](../.github/workflows/release.yml)
   workflow on `main` from the Actions tab, or:

   ```sh
   gh workflow run release.yml --ref main
   ```

   A rehearsal takes the version of `@neo4j-labs/nams` and checks that every
   package carries it and every changelog has its heading. It runs the
   production gate and builds every package as the tag will. It then
   [rehearses every publish job](#rehearsals), so it fails when npm, Maven
   Central or the Go tag already has the version. It skips every job in the
   `release` environment, so it publishes nothing, waits for no approval and
   checks no login. Anyone with write access can start it; it refuses to run on
   any other branch.
3. Tag the merged commit on `main` and push the tag:

   ```sh
   git tag -a vX.Y.Z -m "NAMS SDKs X.Y.Z" && git push origin vX.Y.Z
   ```

4. The [Release](../.github/workflows/release.yml) workflow checks that the tag
   is on `main` and that every package carries its version
   (`release-version.js check`). It then runs the production gate,
   [`production-gate.js`](../.github/scripts/production-gate.js): it reads
   `https://memory.neo4jlabs.com/openapi.json`, Swagger 2.0 or OpenAPI 3, and
   fails, naming each one, when `coverage.json` maps an operation in any
   language that production does not serve. Such an SDK method would fail for
   every user until a NAMS release serves it. Meanwhile it builds every
   package without secrets, and rehearses every publish job.
5. Approve the `release` environment for the preflight, `Check the logins`. It
   [checks the login of every registry](#preflight) and publishes nothing. When
   it fails, nothing is published yet: see
   [When a release fails](#when-a-release-fails).
6. Read the warnings of the preflight on the run page: they name what it could
   not check. Then approve the environment for the publish jobs. They run
   together: npm (`@neo4j-labs/nams`, then `@neo4j-labs/nams-ai-provider`, with
   provenance), PyPI (`neo4j-nams`), NuGet (`Neo4j.Nams`), Maven Central
   (`com.neo4jlabs:neo4j-nams`, signed by JReleaser), and the Go module tag
   `sdks/go/vX.Y.Z`. PyPI and NuGet use trusted publishing. npm uses it for a
   package that has a trusted publisher, and
   [`NPM_TOKEN`](#npm-token-and-trusted-publishers) for one that has none.

   `publish-nuget` runs only when the repository variable `NUGET_USER` names
   the nuget.org account of the trusted-publishing policy. A variable of the
   `release` environment does not count, because a job's `if` cannot read it.
   While `NUGET_USER` is unset, the job is skipped and the release goes on
   without C#: the notes of the GitHub Release say that C# is not on nuget.org
   yet, and [C# is published later](#publishing-c-after-the-release). A NuGet
   publish that fails blocks the GitHub Release, as any other does.

   The publishing secrets, `GPG_*`, `MAVEN_CENTRAL_*` and `NPM_TOKEN`, are
   secrets of the `release` environment, not of the repository, where any job
   of any workflow, also one that a PR adds, could read them. Only a `v*` tag
   deploys to `release`, `rafaljanicki` approves each deployment, and a
   repository admin can skip the approval. Script Tests fails when a job reads
   one of them outside `release`.

   Two tag rulesets guard the tags. Only a repository admin can create, move
   or delete a `v*` tag. Only an admin or a deploy key can push an
   `sdks/go/v*` tag, and GitHub does not accept GitHub Actions as a bypass
   actor, so `GITHUB_TOKEN` cannot push one. After the approval, `publish-go`
   pushes the Go tag over SSH with the deploy key whose private key is
   `GO_TAG_DEPLOY_KEY`, a secret of `release` alone.
7. Approve the `release` environment again for the GitHub Release `vX.Y.Z`.
   It carries the R source package, the Java jars and POM, and `SHA256SUMS`,
   and its notes state the NAMS version that production runs (from
   `/v1/version`) and the NAMS commit of the pinned spec.
8. Submit `neo4j.nams_X.Y.Z.tar.gz` from the GitHub Release to CRAN, at
   <https://cran.r-project.org/submit.html>. CRAN mails its confirmation link
   to the maintainer that the R `DESCRIPTION` names (`cre`), who confirms it.
   `rlang-check` in Client Tests runs `R CMD check --as-cran` on every change
   to the package, so the tarball has no warning. Its NOTEs are "New
   submission" the first time, and, while `NEWS.md` is headed
   `(development version)`, that it has no news entries: R reads only a
   heading that names a version.

### Rehearsals

Each publish job has a rehearsal, `rehearse-*`, without secrets. It has the same
steps, which the workflow shares as YAML anchors: the same tools, and the
artifacts of the build jobs in the same directories. Both run
[`publish.sh`](../.github/scripts/publish.sh), the rehearsal with `--dry-run`:

| Job | What its dry run does |
|---|---|
| npm | `npm publish --dry-run` on each tarball. |
| PyPI | `twine check` on what the publish action uploads. The action has no dry run. |
| NuGet | `dotnet nuget push` to a folder. |
| Maven Central | JReleaser's dry run: it checks the POM, signs with a throwaway key and makes the bundle. |
| Go | `git push --dry-run` to an empty repository. |
| GitHub Release | Collects the files, their checksums and the notes, and prints the `gh` command. |

A release runs the rehearsals too, before the preflight. To add or change a
publish step, change `publish.sh`. Script Tests fails when a publish job and its
rehearsal differ in a step, a tool or an artifact, when a publish job can start
after a failed rehearsal or preflight, and when a dispatched run could publish
([`release-rehearsal.test.js`](../.github/scripts/release-rehearsal.test.js)).

### Preflight

The preflight runs in the `release` environment, because the trusted publishers
accept only a job of that environment. One run checks every login, so that you
see every problem at once:

| Registry | What it checks | What it cannot check |
|---|---|---|
| npm | npm accepts the workflow as a trusted publisher of each package. For a package where it does not: npm accepts `NPM_TOKEN`, and its account may write the package. | Whether the trusted publisher or the token may publish directly or only stage a version, which packages the token covers, and whether it may create a package that npm does not have yet. |
| PyPI | PyPI accepts the workflow as a trusted publisher, and has the project `neo4j-nams`. | Whether PyPI accepts the files. |
| NuGet, when `NUGET_USER` is set | nuget.org accepts the trusted-publishing policy. | Whether the policy covers `Neo4j.Nams`. |
| Maven Central | The Central Portal accepts `MAVEN_CENTRAL_*` for a query about `com.neo4jlabs`. `GPG_PRIVATE_KEY` signs a scratch file with `GPG_PASSPHRASE`, and `GPG_PUBLIC_KEY` verifies it. | Whether the account may publish to `com.neo4jlabs`, and whether the key is on a key server. |
| Go | GitHub accepts a push with `GO_TAG_DEPLOY_KEY`, with `git push --dry-run`. | Whether the tag ruleset lets the key create the tag. |

It also cannot see an outage, or a login that expires, between the preflight
and the publish jobs.

The first exchange with a pending publisher makes PyPI create the project
`neo4j-nams`, without a release, and turn the publisher into a normal one. When
the release then stops, the empty project stays, and the next release uses it.

### npm token and trusted publishers

`NPM_TOKEN` must be a granular access token with "Read and write (publish and
stage)" on the `@neo4j-labs` scope, and it must bypass 2FA. npm limits such a
token to 90 days, and plans to
[expire all of them on February 28, 2027](https://github.blog/changelog/2026-12-14-npm-ending-bypass-2fa-direct-publishing-feb-28-2027-whats-next-ga/).

Trusted publishers are to replace it, but keep the token until a release has
published both packages with them. This repository has GitHub's immutable OIDC
subject, and [npm/cli#9969](https://github.com/npm/cli/issues/9969), open on
2026-12-29, reports that npm refuses the trusted publishers of some repositories
that have it.

1. Shortly before you push a tag, add a trusted publisher to each package on
   npmjs.com: the repository `neo4j-labs/project-nams-integrations`, the
   workflow `release.yml`, the environment `release`, with `npm publish`
   allowed. The package must exist first. A trusted publisher that has not
   published within 2 days expires.
2. Read the preflight's npm step. It says for each package whether npm accepts
   the trusted publisher or needs `NPM_TOKEN`.
3. When both packages are published with their trusted publisher, delete
   `NPM_TOKEN` from the `release` environment and revoke it on npmjs.com.

### When a release fails

Never move or delete the tag of a version that a registry has: Maven Central,
npm, PyPI, NuGet and the Go module proxy keep each version for good.

First find out whether the cause is in the repository or outside it. A re-run
uses the workflow, the scripts and the packages of the tag, not those of `main`,
so it repeats every mistake that is in them.

- **Outside the repository**, such as an expired token, a missing trusted
  publisher or an outage: correct it, then open the run and choose "Re-run
  failed jobs", within 30 days of the tag's push. Each publish step skips a
  version that its registry already has.
- **In the repository, and no registry has the version**, as when a build, a
  rehearsal or the preflight fails: correct it in a PR. After the merge, a
  repository admin deletes the tag, and tags the new commit with the same
  version:

  ```sh
  git push origin :refs/tags/vX.Y.Z
  git tag -d vX.Y.Z
  ```

  Set the date in the changelogs again if it has changed.
- **In the repository, and a registry has the version:** correct it in a PR,
  and release every SDK at the next patch version, from step 1. Do not re-run
  the failed run: it could publish the old version to more registries. Leave
  its tag, and reject its waiting approvals. When only the GitHub Release is
  missing, make it by hand instead, from the artifacts of the run.

### Publishing C# after the release

When a release skipped NuGet, publish `Neo4j.Nams` at the same version from
the same tag:

1. On nuget.org, add a trusted-publishing policy for this repository, the
   workflow `release.yml` and the environment `release`. Set the repository
   variable `NUGET_USER` to the account that owns the policy.
2. Within 30 days of the tag's push, the limit that GitHub sets, open the tag's
   Release run and choose "Re-run all jobs". GitHub does not document a re-run
   of a skipped job alone; a re-run of all jobs evaluates each job's condition
   again.
3. Approve the `release` environment for the preflight, and then for the publish
   jobs. The other registries already have the version, so only NuGet gets a
   package.
4. Reject the third approval, for the GitHub Release. The re-run has built the
   jars and the R package again, and would replace the files of the release
   with ones that differ from those on Maven Central and CRAN. The run then
   ends as failed.
5. Edit the C# row in the notes of the GitHub Release: link
   `https://www.nuget.org/packages/Neo4j.Nams/X.Y.Z`.

After the 30 days, or when the re-run skips `publish-nuget` again, push the
package that the tag's run built, with an API key of the nuget.org account in
`NUGET_API_KEY`:

```sh
gh run download <run id> --name nuget --dir nuget
dotnet nuget push 'nuget/*.nupkg' --api-key "$NUGET_API_KEY" --source https://api.nuget.org/v3/index.json
```

GitHub keeps that artifact for 90 days. After that, pack it again from the tag,
as `build-dotnet` does.

## TCK version

Conformance CI runs the TCK at the commit in [`.github/tck-ref`](../.github/tck-ref).
The [TCK Pin](../.github/workflows/tck-pin.yml) workflow checks TCK `main` each
day. When `main` has new commits, it opens a PR that moves the pin, or updates
its open PR.

## E2E tests

The [E2E](../.github/workflows/e2e.yml) workflow runs the e2e suite of every SDK
against the NAMS dev environment, which runs the latest unreleased NAMS build.
It runs on PRs and pushes to `main`, and each night on `main`, so a NAMS
change that breaks an SDK shows up without an SDK PR. On a PR, only the suites
of the SDKs that the PR changes run, and all of them when it changes
`contract/`. Each job logs the NAMS version and commit
it ran against.

The suites read `MEMORY_ENDPOINT` and `MEMORY_API_KEY`, and skip when either
is missing; no suite falls back to production. In CI, `MEMORY_ENDPOINT` is a
repository variable, and each e2e job has a fixed dev workspace,
`sdk-e2e-<job>`. The workspaces stay, because NAMS does not let an API key
delete a workspace. A `mint` job uses `MEMORY_ADMIN_API_KEY`, an account-wide
admin key, to ready those workspaces and create a 24-hour workspace key for
each job of the run. NAMS refuses a key that would outlive the admin key, so
`mint` fails in the admin key's last 24 hours. The workspace key reaches its
job encrypted with the `E2E_KEY_PASSPHRASE` secret, and the job gets it as
`MEMORY_API_KEY`. Each job deletes all memory of its workspace before its
tests, and runs of the same job take turns. In a run from `main`, a `revoke`
job revokes the run's keys at the end, also when a job fails. A PR run has no
`revoke` job: the E2E Sweep revokes its keys. On a PR from a fork, `mint` does
not run and every e2e job skips, and without either secret every e2e job skips
too. To re-run a failed run, re-run all jobs, which on a PR asks for an
approval again: a key works only in the run attempt that minted it.

### The admin key

A job that can read the admin key can send it anywhere, so the key is a
secret of two environments, not of the repository:

| Environment | Who may deploy | Required reviewer | Jobs |
|---|---|---|---|
| `e2e-admin` | `main` only | none | `mint` and `revoke` of a push, schedule or dispatch run, and the E2E Sweep |
| `e2e-admin-pr` | any ref | `rafaljanicki` (self-review allowed) | `mint` of a PR run |

GitHub checks the environment of a PR job against the PR's merge ref,
`refs/pull/<n>/merge`, so a PR job cannot use `e2e-admin`. Dispatch E2E and
the E2E Sweep from `main`: from another branch, `e2e-admin` refuses the job.
The test jobs name neither environment, because they run the PR's code; they
hold only their own run's workspace key, and `E2E_KEY_PASSPHRASE` stays a
repository secret.

The jobs with the admin key check out only the `.github/scripts` of `main`,
never the PR's, so an approval lets nothing of the PR run with the key but its
`e2e.yml`. Script Tests fails when a job reads the key without one of the two
environments, or checks out anything else
([`environment-secrets.test.js`](../.github/scripts/environment-secrets.test.js)).

On a PR, the E2E run waits at `mint`, which shows as a deployment to
`e2e-admin-pr` waiting for review, and its test jobs wait with it. The PR's
author sees the E2E checks pending. A required reviewer reads the PR's change
to `e2e.yml`, if it has one, and approves the run with "Review deployments" on
the run page, or rejects it, which fails `mint` and skips every e2e job. A new
push to the PR cancels the waiting run and starts one that waits again.

A PR that changes `e2e-workspace.js` is tested by Script Tests. Its E2E run
mints with `main`'s copy, and runs its own only for `unlock`, `wipe` and
`reset-ontology` in the test jobs, so its changes to `mint`, `revoke` and
`sweep` run live only after it merges.

### E2E Sweep

The [E2E Sweep](../.github/workflows/e2e-sweep.yml) workflow revokes the keys
of PR runs, and those that a lost runner or a failed `revoke` left behind. It
runs each hour. It revokes only keys with a CI label that are older than any
e2e job can run, 90 minutes, and whose run attempt has completed, because the
account also has keys that are not from CI. A PR run's keys therefore last
until the first sweep after they are 90 minutes old and their run has
completed, or until they expire. Run it by hand from `main` with `dry-run` to
see what it would revoke.

## Documentation site

The documentation of the six SDKs is an [Antora](https://antora.org) site in
this directory. `modules/` has one module per SDK (`typescript`, `python`, `go`,
`csharp`, `r`, `java`), each with its pages and its part of the menu
(`nav.adoc`), and `ROOT` with the home page and the text that the SDKs share.
This page and `adr/` are not part of the site.

Build it, and check its links, from the root of the repository, with a Node.js
version in the `engines` range of the TypeScript SDK, which the second command
installs:

```sh
(cd docs && npm ci && npm run build)
(cd sdks/typescript && npm ci && npm run docs:api -- --out ../../docs/build/site/typescript/api)
node .github/scripts/check-docs-links.js docs/build/site
```

The build fails on any Antora warning, such as a broken `xref` or a missing
image. [`check-docs-links.js`](../.github/scripts/check-docs-links.js) then
checks every link within the site, with its fragment, and every link to a path
of this repository; it does not check links to other sites. The second command
adds the reference that TypeDoc generates from the TypeScript SDK, at
`typescript/api/`. Open `docs/build/site/index.html` through a local web server
(`npx http-server docs/build/site`).

The [Documentation](../.github/workflows/docs.yml) workflow runs these steps on
a PR that changes the pages or the TypeScript source, and keeps the built site
as the run's `github-pages` artifact. On a push to `main` it deploys the site to
GitHub Pages, <https://neo4j-labs.github.io/project-nams-integrations/>, which
only people with access to the repository can read while the repository is not
public.

- **Programs.** Nine TypeScript pages show code of an example, exactly: the four
  tutorials, the four modes of the NAMS AI provider, and the Next.js guide.
  The tests of those examples (`docs-tutorials.test.ts`, `docs-pages.test.ts`
  and `docs-page.test.ts`) fail when the two differ, and TypeScript CI runs them
  when either changes. Copy the changed program to its page.
- **Look.** The pages use the UI of the Neo4j documentation, from an unversioned
  bundle that each build fetches, so a new bundle can change the site with no
  change here. `ui/partials/` replaces its header, metadata and scripts, which
  assume a page on neo4j.com. The playbook turns its tracking and its feedback
  form off.
- **NAMS itself.** Pages about the service, such as the REST API and
  authentication, are in the Neo4j Agent Memory documentation, which the
  attribute `agent-memory-docs` in `antora.yml` addresses.

## Claude

The [Claude](../.github/workflows/claude.yml) workflow runs Claude Code on Amazon
Bedrock for the SDK work of a NAMS sync:

- **Chunk PR.** When a bot PR merges into `main`, Claude maps the operations
  that it added as `pending` in all six SDKs, on the branch
  `claude/nams-sync-<bot PR>`. The job checks Claude's commits, pushes the
  branch and opens the chunk PR, which links the bot PR and the NAMS PR.
  To run it again, delete the branch and run the workflow from `main` with
  the bot PR's number (`gh workflow run claude.yml -f bot-pr=<number>`).
- **`@claude` on a PR.** A comment on a PR's conversation that mentions
  `@claude` starts Claude on that PR's branch, and Claude pushes its commits
  to it. It needs write access, and a PR from a branch of this repository
  that is not a bot PR; a review comment does not start it. The `audit` job
  then checks what Claude pushed.

The jobs read the variables `CLAUDE_AWS_ROLE_ARN`, `CLAUDE_AWS_REGION` and
`CLAUDE_MODEL`, an inference profile ID such as
`us.anthropic.claude-sonnet-5-5`, from the `claude` environment, which only
`main` may deploy to. The role may only call Bedrock models, and trusts only
this workflow on `main` in that environment;
its credentials last an hour, so a run that does not finish in 50 minutes
stops. With the `nams-sdk-sync` App (`SDK_SYNC_APP_ID` and
`SDK_SYNC_APP_PRIVATE_KEY`), Claude's pushes start CI; without it, the
workflow token pushes, and CI starts when the PR is closed and reopened.
The rules that Claude follows in these runs are in [`AGENTS.md`](../AGENTS.md).
