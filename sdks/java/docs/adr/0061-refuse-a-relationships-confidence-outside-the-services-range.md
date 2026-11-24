---
status: accepted
---

# Refuse a relationship's confidence outside the service's range, in an add and a bulk add

NAMS now refuses a relationship confidence of 0 or below, where it stored 1, as it refuses one above 1: `POST /v1/relationships` answers 400 `invalid_confidence`, and `POST /v1/relationships/bulk` reports the item's error and writes the others. Its spec declares `confidence` above 0 and at most 1. [ADR 0059](0059-send-a-relationships-confidence-when-it-is-added.md) had `addRelationship` send a confidence of 0 or below, and `bulkAddRelationships` check no item's confidence.

Both methods now check each confidence before the method returns a future, on both transports: one of 0 or below or above 1, which the service refuses, or NaN or an infinity, which JSON cannot carry, throws `IllegalArgumentException` with the message `confidence must be above 0 and at most 1`. In a bulk add, one such item fails the whole call, and no relationship is sent. A null confidence sends none, and the service takes 1.

On the bridge the check comes first. A confidence that passes it then fails `addRelationship` with `NotSupportedException`, as ADR 0059 has it, and `bulkAddRelationships`, which the TCK bridge protocol has no method for, fails its future with `NotSupportedException` whatever the items.

The other five SDKs refuse the same confidences, in their add and bulk add, with their validation error.

This amends ADR 0056 and ADR 0059.

## Considered options

- **Leave an item's confidence to the service in a bulk add**, as ADR 0059 did: the service writes the others and reports that one in its outcome. The client can check the value before any request, and a NaN or an infinity, which JSON cannot carry, never reaches the service as itself.
- **Send the items that pass, and report the others in the result.** The outcomes would mix the service's results with the client's, and their indexes would no longer be the service's.
- **Refuse only a confidence of 0 or below in a bulk add.** One above 1 would still reach the service, which refuses it the same way.
