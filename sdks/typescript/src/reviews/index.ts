/**
 * The entity-resolution review queue: the pairs of entities that NAMS's
 * resolver found alike but not alike enough to merge on its own. REST only:
 * the bridge transport has none of these methods.
 *
 * The queue spans every user's memory in the workspace. It lists a pending
 * pair only while its two entities share a neighbouring entity.
 */

import type { Transport } from "../transport/index.js";

/**
 * `confirm` merges the source into the target; `merge_into` merges it into
 * `mergeInto` instead; `reject` records that the two differ; `skip` takes the
 * pair out of the queue without a decision.
 */
export type ReviewAction = "confirm" | "reject" | "merge_into" | "skip";

/**
 * `pending`: the queue; `decided`: confirmed, redirected and rejected pairs;
 * `skipped`: the pairs that a reviewer skipped.
 */
export type ReviewListStatus = "pending" | "decided" | "skipped";

/** `type_conflict`: the two entities have different types; `similarity`: the same type. */
export type ReviewBand = "type_conflict" | "similarity";

/**
 * `confirmed`: the source was merged into the target; `redirected`: it was
 * merged into `mergedInto`, another entity.
 */
export type ReviewPairStatus = "pending" | "confirmed" | "redirected" | "rejected" | "skipped";

/** Two entities that the resolver proposed as one: the source, merged into the target on a confirm. */
export interface ReviewPair {
  /** What NAMS names the pair by: the first 8 bytes of sha256 of `<sourceId>→<targetId>`, in hex. */
  pairId: string;
  sourceId: string;
  sourceName: string;
  sourceType: string;
  targetId: string;
  targetName: string;
  targetType: string;
  /** The resolver's match score, between 0 and 1. */
  confidence: number;
  /** How the resolver matched the two entities. */
  method: string;
  /** Why the resolver matched them; for a skipped pair, the reason given with the skip. */
  evidence?: string;
  /** When the resolver proposed the pair. */
  createdAt: string;
  status?: ReviewPairStatus;
  /** When the pair was decided or skipped. */
  reviewedAt?: string;
  /** Who decided or skipped the pair. */
  reviewedBy?: string;
  /** The entity that the source was merged into, on a confirmed or redirected pair. */
  mergedInto?: string;
  /** How many other pending pairs include the source or the target; 0 for a decided or skipped pair. */
  relatedPairs: number;
  /** How many relationships of the source a confirm moves onto the target; 0 for a decided or skipped pair. */
  mergeRelCount: number;
}

export interface ListReviewsOptions {
  /** NAMS's default is `pending`. */
  status?: ReviewListStatus;
  /** Only this band of the pending queue; NAMS ignores it for `decided` and `skipped`. */
  band?: ReviewBand;
  /** Page size, 1 to 200; NAMS's default is 50. */
  limit?: number;
  /** Pairs to skip. */
  offset?: number;
}

/** One page of {@link ReviewsClient.list}. */
export interface ReviewPage {
  /**
   * Pending pairs come highest confidence first, or grouped by conflicting
   * type pair for the `type_conflict` band; decided and skipped pairs come
   * newest decision first.
   */
  pairs: ReviewPair[];
  /**
   * NAMS returned as many pairs as the limit (50 when none is given), so
   * another page may follow. A decision takes a pair out of the pending queue,
   * which moves the pairs after it forward.
   */
  truncated: boolean;
}

export interface ReviewCounts {
  /** Pairs in the pending queue. */
  pending: number;
  /** Confirmed and redirected pairs. */
  confirmed: number;
  rejected: number;
  skipped: number;
  /** Pending pairs whose two entities have different types. */
  pendingTypeConflict: number;
  /** Pending pairs whose two entities have the same type. */
  pendingSimilarity: number;
}

export interface ReviewTypeConflict {
  sourceType: string;
  targetType: string;
  /** Pending pairs with this source type and target type. */
  count: number;
}

export interface ReviewConfidenceBucket {
  threshold: number;
  /** Pending pairs whose confidence is at least `threshold`. */
  atOrAbove: number;
}

/** The result of {@link ReviewsClient.getStats}. */
export interface ReviewStats {
  counts: ReviewCounts;
  /** The five most frequent conflicting type pairs of the pending queue, most frequent first. */
  topTypeConflicts: ReviewTypeConflict[];
  /**
   * How many pending pairs have at least each confidence, for the thresholds
   * 0.99, 0.95, 0.9, 0.85, 0.8, 0.7 and 0.5; empty when no pair is pending.
   */
  confidenceDistribution: ReviewConfidenceBucket[];
}

export interface DecideReviewOptions {
  /** With `merge_into`: the entity to merge the source into; NAMS reads none as the target. */
  mergeInto?: string;
  /**
   * With `confirm`, or `merge_into` onto the target: the type that the merged
   * entity gets, the source's or the target's. A reopen restores the type.
   */
  resolvedType?: string;
  /** With `skip`: why the pair was skipped, which a list of skipped pairs reads as its `evidence`. */
  skipReason?: string;
}

/** The result of {@link ReviewsClient.decide}. */
export interface ReviewDecision {
  status: Exclude<ReviewPairStatus, "pending">;
  sourceId: string;
  targetId: string;
  /** The entity that the source was merged into; only when `confirmed` or `redirected`. */
  mergedInto?: string;
  /** The `resolvedType` sent, empty when none was; only when `confirmed` or `redirected`. */
  resolvedType?: string;
  reviewedBy?: string;
}

/** The result of {@link ReviewsClient.reopen}. */
export interface ReopenedReview {
  /** The pair is pending again, or already was. */
  status: "pending";
  sourceId: string;
  targetId: string;
  /** The pair was confirmed or redirected, and NAMS reversed its merge. */
  reversedMerge: boolean;
}

/** The pairId that NAMS names the pair `sourceId` → `targetId` by. */
async function pairIdOf(sourceId: string, targetId: string): Promise<string> {
  const digest = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(`${sourceId}\u2192${targetId}`));
  return Array.from(new Uint8Array(digest, 0, 8), (b) => b.toString(16).padStart(2, "0")).join("");
}

export class ReviewsClient {
  constructor(private readonly transport: Transport) {}

  /** One page of the review queue: the pending pairs, or those decided or skipped. Needs `entities:read`. */
  async list(options?: ListReviewsOptions): Promise<ReviewPage> {
    return this.transport.request<ReviewPage>("list_reviews", {
      status: options?.status,
      band: options?.band,
      limit: options?.limit,
      offset: options?.offset,
    });
  }

  /** The queue's counts, its most frequent type conflicts and its confidence distribution. Needs `entities:read`. */
  async getStats(): Promise<ReviewStats> {
    return this.transport.request<ReviewStats>("get_review_stats", {});
  }

  /**
   * Decide the pending pair `sourceId` → `targetId`, as {@link ReviewPair}
   * names it. A confirm or `merge_into` merges the source away, and moves the
   * source's other pending pairs onto the entity it was merged into. NAMS
   * answers HTTP 409 for a pair that is not pending, and 422
   * (`cross_user_merge`) for a merge of two users' entities. Needs
   * `entities:write`.
   */
  async decide(sourceId: string, targetId: string, action: ReviewAction, options?: DecideReviewOptions): Promise<ReviewDecision> {
    return this.transport.request<ReviewDecision>("decide_review", {
      pair_id: await pairIdOf(sourceId, targetId),
      source_id: sourceId,
      target_id: targetId,
      action,
      merge_into: options?.mergeInto,
      resolved_type: options?.resolvedType,
      skip_reason: options?.skipReason,
    });
  }

  /**
   * Put the pair `sourceId` → `targetId` back in the queue, reversing its
   * merge and any type it set; a pending pair stays as it is. NAMS answers
   * HTTP 404 for a pair it does not have, and 409 when the source has since
   * been merged into another entity or the target's type has changed. Needs
   * `entities:write`.
   */
  async reopen(sourceId: string, targetId: string): Promise<ReopenedReview> {
    return this.transport.request<ReopenedReview>("reopen_review", {
      pair_id: await pairIdOf(sourceId, targetId),
      source_id: sourceId,
      target_id: targetId,
    });
  }
}
