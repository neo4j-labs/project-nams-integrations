---
status: accepted
---

# Work the entity-resolution review queue over REST

NAMS's resolver merges an Entity into an existing one when their score reaches the workspace's auto-merge threshold, and queues the two for a person to review when it falls between the review and auto-merge thresholds, or when they share a name but not a type. NAMS 2.4.1 serves that queue under `/v1/reviews`: nine operations, of which the client maps four, the ones an agent works the queue with. The TCK bridge protocol, at the pinned TCK commit, has no Bridge Method for any of them, so they are REST only, as [ADR 0034](0034-manage-api-keys-on-rest-only.md) has it: on the bridge each completes its future with `NotSupportedException` without a request.

`MemoryClient` gains a seventh namespace, `reviews()`, a `review.ReviewsClient`, as in the other five SDKs. `list(ListReviews)` reads one page of `GET /v1/reviews`: the pending pairs, or the decided or the skipped ones, one band of the pending queue, and the limit and offset, each sent only when given. NAMS sends no cursor, no total and no flag for a following page, so the `ReviewPage` reports `truncated` when NAMS returned as many pairs as the limit, or as its default of 50 when none was sent, as `listEntities` does ([ADR 0036](0036-page-conversations-and-cypher-rows-and-flag-cut-off-reads.md)). The client never follows it. `getStats()` reads `GET /v1/reviews/stats` into a `ReviewStats`.

`decide(DecideReview)` sends `POST /v1/reviews/{pairId}/decision`, and `reopen(UUID, UUID)` `POST /v1/reviews/{pairId}/reopen`. NAMS names a pair by the first 8 bytes of the SHA-256 of its source and target identities joined by `→`, in hex, and refuses a pairId that does not match the source and target in the body. The client takes the two Entities, as a `ReviewPair` names them or as `bulkAddEntities` reports an Entity that NAMS queued for review (its identity and `duplicateOf`), and computes the pairId from them. A `DecideReview` carries the action, `CONFIRM`, `REJECT`, `MERGE_INTO` or `SKIP`, and the field that goes with it: the Entity to merge into, the type the merged Entity gets, or the reason for a skip. The client sends what it is given and leaves to NAMS the check of a field that does not go with the action.

The results read the fields that the pinned spec declares. A status is the service's string, since the statuses of a pair, a decision and a reopened pair differ and NAMS may add one; the actions, list statuses and bands that the client sends are enums. A pair's times are `Instant`s and its Entities `UUID`s.

The client excludes the other five operations as the console's: the clusters of the queue and their resolve, the pending badge, which `getStats` also counts, the bulk confirm and the reopen of a whole bulk or cluster run.

The other five SDKs map the four operations alike, under the same names, and compute the pairId the same way.

This amends ADR 0029.

## Considered options

- **Take the pairId from the caller as well.** A caller that holds the two Entities from `bulkAddEntities` would have to hash them, or list the queue to find the pair.
- **Follow the list to its last page.** Every decision takes a pair out of the pending queue and moves the pairs after it forward, so the pages of one walk would skip pairs; an agent reads the first page again after it decides.
- **Map the bulk confirm.** NAMS reports only counts for a bulk run: it ignores the failure of a pair's writes and counts the pair as confirmed, so the client could not report the outcome of each pair, as it does for a bulk write ([ADR 0056](0056-add-entities-and-relationships-in-bulk-and-expand-the-graph-over-rest.md)).
- **Read the statuses into enums.** A status that a later NAMS adds would fail the read of a whole page.
