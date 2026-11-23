package com.neo4jlabs.nams.review;

import com.neo4jlabs.nams.MemoryClient;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * The entity-resolution review queue: the pairs of Entities that the service's resolver found alike but not alike
 * enough to merge on its own. Obtained from {@link MemoryClient#reviews()}. The operations are hosted-only: on the
 * bridge transport they fail with {@link com.neo4jlabs.nams.exception.NotSupportedException} before any request.
 *
 * <p>The queue spans every user's memory in the workspace. It lists a pending pair only while its two Entities share
 * a neighbouring Entity. A pair is named by its source and target, as the service names it; the client computes the
 * pair's {@code pairId} from them.
 */
public interface ReviewsClient {
    /**
     * Reads the first page of the pending queue, at the service's default size. Delegates to
     * {@link #list(ListReviews)}.
     *
     * @return a future containing the page
     */
    default CompletableFuture<ReviewPage> list() {
        return list(new ListReviews(null, null, null, null));
    }

    /**
     * Reads one page of the review queue: the pending pairs, or those decided or skipped. The service answers a limit
     * outside 1 to 200 with HTTP 400 {@code invalid_limit}. Needs the {@code entities:read} scope.
     *
     * @param request the part of the queue, the band, the limit and the offset
     * @return a future containing the page
     * @throws NullPointerException if {@code request} is null
     */
    CompletableFuture<ReviewPage> list(ListReviews request);

    /**
     * Reads the queue's counts, its most frequent type conflicts and its confidence distribution. Needs the
     * {@code entities:read} scope.
     *
     * @return a future containing the statistics
     */
    CompletableFuture<ReviewStats> getStats();

    /**
     * Decides a pending pair with no merge target, type or reason. Delegates to {@link #decide(DecideReview)}.
     *
     * @param sourceId the pair's source Entity
     * @param targetId the pair's target Entity
     * @param action what to do with the pair
     * @return a future containing the decision
     * @throws NullPointerException if an argument is null
     */
    default CompletableFuture<ReviewDecision> decide(UUID sourceId, UUID targetId, ReviewAction action) {
        return decide(new DecideReview(sourceId, targetId, action, null, null, null));
    }

    /**
     * Decides a pending pair. A confirm or a merge into another Entity merges the source away, and moves the source's
     * other pending pairs onto the Entity it was merged into. The service answers HTTP 409 for a pair that is not
     * pending, and 422 ({@code cross_user_merge}) for a merge of two users' Entities. Needs the
     * {@code entities:write} scope.
     *
     * @param request the pair, the action, and the merge target, type or reason that goes with it
     * @return a future containing the decision
     * @throws NullPointerException if {@code request} is null
     */
    CompletableFuture<ReviewDecision> decide(DecideReview request);

    /**
     * Puts a pair back in the queue, reversing its merge and any type it set; a pending pair stays as it is. The
     * service answers HTTP 404 for a pair it does not have, and 409 when the source has since been merged into another
     * Entity or the target's type has changed. Needs the {@code entities:write} scope.
     *
     * @param sourceId the pair's source Entity
     * @param targetId the pair's target Entity
     * @return a future containing the reopened pair
     */
    CompletableFuture<ReopenedReview> reopen(UUID sourceId, UUID targetId);
}
