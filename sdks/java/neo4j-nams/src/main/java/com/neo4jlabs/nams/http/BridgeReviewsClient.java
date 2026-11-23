package com.neo4jlabs.nams.http;

import com.neo4jlabs.nams.exception.NotSupportedException;
import com.neo4jlabs.nams.review.DecideReview;
import com.neo4jlabs.nams.review.ListReviews;
import com.neo4jlabs.nams.review.ReopenedReview;
import com.neo4jlabs.nams.review.ReviewDecision;
import com.neo4jlabs.nams.review.ReviewPage;
import com.neo4jlabs.nams.review.ReviewStats;
import com.neo4jlabs.nams.review.ReviewsClient;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * The review queue over the TCK bridge protocol, which has no review method: each operation fails with
 * {@link NotSupportedException} before any request.
 */
final class BridgeReviewsClient implements ReviewsClient {
    private final BridgeCalls bridge;

    BridgeReviewsClient(BridgeCalls bridge) {
        this.bridge = bridge;
    }

    @Override
    public CompletableFuture<ReviewPage> list(ListReviews request) {
        Objects.requireNonNull(request, "request");
        return bridge.notSupported("listReviews");
    }

    @Override
    public CompletableFuture<ReviewStats> getStats() {
        return bridge.notSupported("getReviewStats");
    }

    @Override
    public CompletableFuture<ReviewDecision> decide(DecideReview request) {
        Objects.requireNonNull(request, "request");
        return bridge.notSupported("decideReview");
    }

    @Override
    public CompletableFuture<ReopenedReview> reopen(UUID sourceId, UUID targetId) {
        return bridge.notSupported("reopenReview");
    }
}
