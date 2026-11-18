---
status: accepted
---

# Return what NAMS reports for a relationship

`POST /v1/relationships` answers with the relationship's `id`, `sourceId`, `targetId` and `relationshipType`, and with `predicate`, `confidence` and `created`. NAMS stores a type that the workspace does not allow under its fallback type, `RELATED_TO`, and keeps the type as written in `predicate`; it sends an empty `predicate` otherwise. `confidence` is 1.0 unless the caller sends one. A write is idempotent per source, type and target: `created` is false when NAMS re-asserted a relationship that already existed, and averaged its confidence.

`Relationship` carries the three as nullable components, `predicate`, `confidence` and `created`, with `Optional` views, as [ADR 0012](0012-store-nullable-domain-state-directly.md) decides. The REST transport reads an empty `predicate` as null. The TCK bridge protocol's `Relationship` has none of the three, so the bridge transport leaves them null. The four-argument constructor remains. The other five SDKs return the same fields.

`addRelationship` still sends no `confidence`, so NAMS stores 1.0, or averages 1.0 into the confidence of a relationship that exists.
