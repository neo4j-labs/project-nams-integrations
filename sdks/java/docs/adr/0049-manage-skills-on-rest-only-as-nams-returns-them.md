---
status: accepted
---

# Manage Skills on REST only, as NAMS returns them

NAMS distills Skills from a workspace's memory: procedures grounded in the Agent Steps, Tool Calls, Messages and Entities they came from, which a person reviews and publishes as agentskills.io `SKILL.md` packages. The client maps 14 operations of the pinned spec's Skills tag: the capabilities of the deployment, generating a Skill and reading its distillation run, listing and reading Skills, reviewing, publishing and deleting one, the published list, downloading a package, verifying its attestation, explaining its provenance, its drift, and the governance audit. The console's flows stay out of the client: bulk review, the auto-suggest scan, the run activity list and step repair. Editing a Skill, committing an edit and extracting a sub-procedure stay unmapped while the pinned spec declares no request body for them.

`MemoryClient.skills()` returns `skill.SkillsClient`, an interface in a new `skill` package that owns its types and uses only the root and the exception package, as [ADR 0022](0022-organize-packages-around-memory-operations.md) has the other capability packages do. The method names are those of the TypeScript client: `getCapabilities`, `generate`, `getRun`, `list`, `get`, `review`, `publish`, `delete`, `listPublished`, `download`, `verify`, `explainProvenance`, `getDrift` and `getGovernance`. `generate` takes a `SkillScope`, built by one factory per scope type, or a `GenerateSkill` that adds a name hint, the Skill to distill a new version of, and a `SkillProcedureFormat`. `review` takes a `SkillReviewDecision` and, in an overload, feedback. The version-reading methods have an overload that names a version. Skill, version and run identities are strings, as NAMS forms them; Conversation, trace and Entity identities in a scope are UUIDs.

The pinned spec declares every Skills response as an object with no properties, so the client reads none of them: each method returns the JSON object as NAMS sends it, as an immutable `Map<String, Object>` that keeps the service's order and its null values, with nested objects and arrays immutable too. `download` returns the package's bytes, which `RestCalls` reads without decoding them. When NAMS declares the response schemas, typing the results changes these signatures.

The TCK bridge protocol has no Skills method, so every `skills()` operation completes its future with `NotSupportedException` on the bridge transport before any request, as the API-key operations of [ADR 0034](0034-manage-api-keys-on-rest-only.md) do.

This amends [ADR 0029](0029-group-operations-into-the-namespaces-of-the-other-sdks.md), which grouped the operations into five namespaces.
