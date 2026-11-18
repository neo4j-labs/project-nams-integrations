---
status: accepted
---

# Merge duplicate Entities over REST

NAMS 2.4.1 answers `POST /v1/entities/{id}/merge` and `PUT /v1/entities/{id}` with the Entity under `entity`. The merge returns the Entity that remains: NAMS resolves a target that was itself merged away to the Entity it was merged into, so the one that remains may not be the target. The merge takes no name.

Over REST, `mergeDuplicateEntities` sends `POST /entities/{sourceId}/merge` with the target and returns the Entity of the answer, where [ADR 0029](0029-group-operations-into-the-namespaces-of-the-other-sdks.md) had it fail with `NotSupportedException`. With a canonical name it then sends `PUT /entities/{id}` with that name, for the Entity that the merge returned, and returns the Entity of that answer. The other five SDKs send the same two requests. The bridge still posts `merge_duplicate_entities` with the canonical name.

The two requests are not one transaction. When the PUT fails, the merge has happened, and the future fails with the PUT's failure, as `updateEntity` reports it; the client undoes nothing and reports no partial result. A caller that sees the failure can read the Entity, or set the name with `updateEntity`, and each request keeps the retry rules of [ADR 0030](0030-type-rest-failures-and-retry-refusals.md). A cancel of the future cancels the request in flight and sends no further request.

`updateEntity` returns the Entity of the PUT's answer, and no longer reads it with `GET /entities/{id}` afterwards as [ADR 0031](0031-send-put-through-the-transport-seam.md) had it.
