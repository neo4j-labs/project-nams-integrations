# Java client coding standards

## Design and implementation

Use [GLOSSARY.md](GLOSSARY.md) for shared domain language. Read the ADRs for every affected concern below and follow their supersession and refinement notes. Record durable design decisions in ADRs; plans and research remain ephemeral working notes.

### API and concurrency

- **Packages and operation contract:** [capability packages and complete MemoryClient seam (0022)](docs/adr/0022-organize-packages-around-memory-operations.md).

- **Client configuration:** [immutable validated settings and base URL initialization logging (0023)](docs/adr/0023-build-validated-client-configuration.md), amended by [the workspace of an Admin API key (0046)](docs/adr/0046-name-the-workspace-of-an-admin-api-key.md) and [a token provider in place of the API key (0052)](docs/adr/0052-administer-workspaces-on-rest-only-with-a-user-token.md).

- **API boundaries:** [namespaces and methods shared with the other SDKs (0029)](docs/adr/0029-group-operations-into-the-namespaces-of-the-other-sdks.md), amended by [API keys on REST only, as NAMS models them (0034)](docs/adr/0034-manage-api-keys-on-rest-only.md), [clearing the whole workspace over REST (0035)](docs/adr/0035-clear-the-whole-workspace-over-rest.md), [starting a reasoning trace over REST (0037)](docs/adr/0037-start-a-reasoning-trace-over-rest.md), [tool statistics over REST (0039)](docs/adr/0039-read-tool-statistics-over-rest.md), [merging duplicate Entities over REST (0040)](docs/adr/0040-merge-duplicate-entities-over-rest.md) and [adding a reasoning step over REST (0041)](docs/adr/0041-add-a-reasoning-step-over-rest.md) and [completing a reasoning trace over REST (0042)](docs/adr/0042-complete-a-reasoning-trace-over-rest.md) and [reading a reasoning trace with its steps over REST (0043)](docs/adr/0043-read-a-reasoning-trace-with-its-steps-over-rest.md), [listing reasoning traces over REST, one page at a time (0044)](docs/adr/0044-list-reasoning-traces-over-rest-one-page-at-a-time.md) and [similar reasoning traces over REST (0045)](docs/adr/0045-find-similar-reasoning-traces-over-rest.md) and [purging extracted data on delete and reading extraction status over REST (0047)](docs/adr/0047-purge-extracted-data-on-delete-and-read-extraction-status.md), [Ontologies over REST (0048)](docs/adr/0048-manage-ontologies-over-rest.md), [Skills on REST only, as NAMS returns them (0049)](docs/adr/0049-manage-skills-on-rest-only-as-nams-returns-them.md), [one user per operation (0050)](docs/adr/0050-scope-each-operation-to-one-user.md), [the reasoning parts that only NAMS takes, and step search, over REST (0051)](docs/adr/0051-carry-the-reasoning-parts-that-only-nams-takes-and-search-steps-over-rest.md), [workspace administration on REST only, with a user token where NAMS needs one (0052)](docs/adr/0052-administer-workspaces-on-rest-only-with-a-user-token.md), [the paging and filter options that only NAMS takes, refused on the bridge (0053)](docs/adr/0053-refuse-on-the-bridge-the-paging-and-filter-options-that-only-nams-takes.md), [typed Skills results, and the ontology and workspace answers that NAMS now declares (0054)](docs/adr/0054-type-skills-results-and-catch-up-ontology-and-workspace-answers.md), [related Entities over REST, with their hop counts (0055)](docs/adr/0055-read-related-entities-over-rest-with-their-hop-counts.md) and [Entities and relationships in bulk, and the graph expansion, over REST (0056)](docs/adr/0056-add-entities-and-relationships-in-bulk-and-expand-the-graph-over-rest.md), [the entity-resolution review queue over REST (0057)](docs/adr/0057-work-the-entity-resolution-review-queue-over-rest.md) and [pending types listed and mapped over REST (0058)](docs/adr/0058-list-and-map-pending-types-over-rest.md), [a relationship's confidence, sent when it is added (0059)](docs/adr/0059-send-a-relationships-confidence-when-it-is-added.md), [live domain handles (0002)](docs/adr/0002-domain-oriented-java-memory-client.md), [integration-owned orchestration (0007)](docs/adr/0007-keep-agent-workflow-orchestration-outside-core.md), [REST and bridge transports, and bridge conformance (0028)](docs/adr/0028-speak-the-tck-bridge-protocol-as-a-second-transport.md), superseding 0014 and 0026.
- **Async and blocking:** [operation return types (0001)](docs/adr/0001-completablefuture-for-java-client.md), [bounded waits, exception identity, and future preservation (0018)](docs/adr/0018-bound-waits-without-mutating-futures.md).

### Models

- **State and identity:** [nullable storage and optional views (0012)](docs/adr/0012-store-nullable-domain-state-directly.md), refining 0009–0010, and applied to relationships by [what NAMS reports for a relationship (0038)](docs/adr/0038-return-what-nams-reports-for-a-relationship.md); [open entity types (0008)](docs/adr/0008-keep-entity-types-open.md), [opaque tool payloads (0010)](docs/adr/0010-keep-tool-call-payloads-opaque.md), [UUID equality (0011)](docs/adr/0011-use-domain-identity-equality.md).
- **Collections and history:** [required read arrays and optional collections (0015)](docs/adr/0015-distinguish-missing-read-results-from-empty-memory.md), [metadata and display snapshots (0016)](docs/adr/0016-preserve-conversation-metadata-on-live-handles.md), [bounded reads in service order (0017)](docs/adr/0017-expose-bounded-history-in-service-order.md), amended by [pages and cut-off reads (0036)](docs/adr/0036-page-conversations-and-cypher-rows-and-flag-cut-off-reads.md) and [pages of reasoning traces (0044)](docs/adr/0044-list-reasoning-traces-over-rest-one-page-at-a-time.md).

Expose collections directly as immutable maps or lists, using empty values for optional absence.

### HTTP and failures

For transport, codecs, dependencies, or failures: [application HTTP clients through a published seam (0024)](docs/adr/0024-reuse-application-http-clients.md), superseding 0005, which superseded 0004, and amended by [PUT through the seam, without a LangChain4j adapter (0031)](docs/adr/0031-send-put-through-the-transport-seam.md), itself amended by [0040](docs/adr/0040-merge-duplicate-entities-over-rest.md); [internal codecs and optional dependencies (0003)](docs/adr/0003-optional-internal-json-adapters.md), refined by [runtime Jackson 3 or Jackson 2 selection (0025)](docs/adr/0025-select-jackson-major-at-runtime.md); [client-owned exceptions (0006)](docs/adr/0006-use-client-owned-exceptions.md), refined for REST by [typed REST failures and retries of refusals (0030)](docs/adr/0030-type-rest-failures-and-retry-refusals.md).

For HTTP changes, follow [0013](docs/adr/0013-validate-traffic-against-published-openapi.md): validate recorded exchanges synchronously against the [pinned spec](../../contract/nams-openapi.json), retaining focused behavioral assertions alongside schema checks; the NAMS sync updates the pinned spec with a bot PR. Give every client operation its own `MemoryClientContractTest` test, which `LiveContractIT` reruns against the published contract, and call it on the live service in `HostedServiceIT`. Every method that [`contract/coverage.json`](../../contract/coverage.json) maps for Java has a `PinnedContractTest` case against the shared fixture of its operation.

### Logging

For logging configuration, severity, or events: [application-owned JDK logging (0019)](docs/adr/0019-use-application-owned-jdk-logging.md), [caller-owned failure severity (0020)](docs/adr/0020-leave-operation-failure-severity-to-callers.md), [operation observations and content exclusion (0021)](docs/adr/0021-observe-operations-without-exposing-content.md).

### Build and release

- **Versions and releases:** [POM-owned revision and source-triggered GitHub Releases (0027)](docs/adr/0027-release-from-the-pom-revision.md).

## Verification and delivery

For client changes, run `mvn -f sdks/java/pom.xml -pl neo4j-nams -am test` from the repository root.

Format with `mvn -f sdks/java/pom.xml -pl neo4j-nams spotless:apply`; local builds also format, while builds with `CI=true` only check, and fail on formatting. The client test command fails on compiler and Error Prone warnings, Checkstyle violations, and the architecture rules in `com.neo4jlabs.nams.architecture`; fix the code rather than suppressing a rule.

For hosted verification or source delivery, follow [CI](AGENTS.md#ci); report skipped hosted checks separately from passing tests.
