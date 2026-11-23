---
status: accepted
---

# Send a relationship's confidence when it is added

NAMS takes a `confidence` on `POST /v1/relationships`, and stores it on the relationship. The client could not send one: `addRelationship(UUID, UUID, String, Map, String)` had no parameter for it, and REST sent none, so every relationship that the client added had NAMS's confidence of 1. `bulkAddRelationships` sends one per item since [ADR 0056](0056-add-entities-and-relationships-in-bulk-and-expand-the-graph-over-rest.md), in the `NewRelationship` record.

`addRelationship(NewRelationship)` now takes that record, as `addEntity(NewEntity)` takes the record of `bulkAddEntities`, and replaces `addRelationship(UUID, UUID, String, Map, String)`. Nothing has been published under `com.neo4jlabs:neo4j-nams`, so the old method goes without deprecation, as in [ADR 0050](0050-scope-each-operation-to-one-user.md). A null confidence sends none, and NAMS takes 1; so does NAMS for one of 0 or below, which the client sends.

On both transports, a confidence above 1 throws `IllegalArgumentException` with the message `confidence must be a finite number of at most 1` before the method returns a future, since NAMS refuses it with its 400, and so does NaN or an infinity, which JSON cannot carry. `bulkAddRelationships` does not check: NAMS reports a refused item in its outcome and writes the others, and the client leaves that to NAMS.

The TCK bridge protocol's `add_relationship` has no field for a confidence, so on the bridge a confidence fails the future with `NotSupportedException` without a request, as [ADR 0053](0053-refuse-on-the-bridge-the-paging-and-filter-options-that-only-nams-takes.md) has it for the options that only NAMS takes. A user ID fails first, as before.

The other five SDKs take the confidence as an option of their add-relationship method, with the same checks and the same refusal on the bridge.

This amends ADR 0029, ADR 0038 and ADR 0050.

## Considered options

- **A `Double confidence` parameter in the positional method**, `addRelationship(UUID, UUID, String, Double, Map, String)`. A nullable number in the middle of six positional arguments is easy to pass in the wrong place, and the record already names each part.
- **Keep the positional method beside the record one.** Two methods would send the same operation, and the positional one could never carry a confidence.
- **Leave a confidence above 1 to NAMS**, whose 400 fails the future with `BadRequestException`. The caller would learn of an argument the client can check only after a request.
- **Check the confidence of each item of a bulk add too.** One item NAMS would refuse would fail the whole call, where NAMS writes the others and reports that one.
