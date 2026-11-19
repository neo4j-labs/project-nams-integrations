# project-nams-integrations

The client SDKs for NAMS, the Neo4j Agent Memory Service, and how they stay in
sync with the NAMS API.

## Language

**Pinned spec**:
The copy of the NAMS OpenAPI spec that the SDKs are tested against. It records
the NAMS commit and PR it came from.

**Coverage manifest**:
The file that maps each NAMS operation (`METHOD /path`) to the SDK method in
each language, or marks it `pending` or `excluded` with a reason.

**`pending`**:
A manifest state for an operation that NAMS has and no SDK maps yet. CI reports
it but does not fail.

**Bot PR**:
The PR that the NAMS sync job opens. It updates the pinned spec and the coverage
manifest.

**Chunk PR**:
A PR that does one chunk of SDK work in all six SDKs.

**Chunk run**:
The Claude workflow run that maps the operations that a merged bot PR added as
`pending`, and opens the chunk PR.

**Fix run**:
The Claude workflow run that an `@claude` comment starts on a PR's branch.
