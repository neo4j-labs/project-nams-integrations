---
status: accepted
---

# Manage Ontologies over REST

> Amended by [ADR 0058](0058-list-and-map-pending-types-over-rest.md): the pinned spec declares the pending types, and `listPendingTypes` and `mapPendingType` list them and map one, on REST only.

NAMS 2.4.1 serves the Ontologies that extraction validates against under `/v1/ontologies`: it lists the system templates and the workspace's own Ontologies, reads one with its versions or one version by revision, reads the active schema with the version it is bound to, clones a template, creates and revises an Ontology, binds a version, deletes an Ontology, converts an external document into a draft, diffs two revisions, and queues and reads a migration job. Its fields are snake_case, and a version carries its schema as JSON text in `schema_json`.

`MemoryClient` gains `ontology()`, an `OntologyClient` with `list`, `get`, `getActive`, `cloneTemplate`, `create`, `update`, `activate`, `delete`, `importDocument`, `diff`, `migrate` and `getMigration`: the names that the other five SDKs use. The TypeScript names of 0.6.0, `clone` and `import`, became `cloneTemplate` and `importDocument`, because `import` is a Java keyword and R6 reserves `clone`.

The types live in the `ontology` package and carry every field that the pinned spec declares, so a schema read from one version and stored as the next keeps them all, with one exception: a version has no parent version id, because NAMS never sets the `parent_version_id` that the pinned spec declares on it. A version's `document()` is read from `schema_json`, and is null when that text is not a document. `getActive` reads the response as NAMS sends it: its `document()` is null when the response has no ontology, though NAMS sends one with every 200. A flag that NAMS leaves out is false, and the client leaves out a false flag; a list or map that NAMS leaves out is empty. The pinned spec declares their times as plain strings, so they stay the strings that the service writes rather than `Instant`s. The JSON names `enum` and `default` are Java keywords, so `PropertyDef` names them `enumValues` and `defaultValue`. `ImportDocument` refuses neither content nor a URL with `IllegalArgumentException`, before any request.

The TCK bridge protocol has no ontology method, so each operation completes its future with `NotSupportedException` on the bridge transport before any request, as the API-key operations do under [ADR 0034](0034-manage-api-keys-on-rest-only.md).

NAMS also pauses and resumes a migration and previews extraction on sample text; the console does both, and the client has neither. NAMS reads one version by revision too, but answers with the version and its parsed schema, `{version, ontology}`, where the pinned spec declares the bare version, so the client has no operation for it until a pinned spec declares that response. The lists of pending types declare no fields in the pinned spec, so the client does not read them, nor map a pending type, whose identity only those lists give.

This amends [ADR 0029](0029-group-operations-into-the-namespaces-of-the-other-sdks.md) with a further namespace.
