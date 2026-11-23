package com.neo4jlabs.nams.http;

import com.neo4jlabs.nams.review.DecideReview;
import com.neo4jlabs.nams.review.ListReviews;
import com.neo4jlabs.nams.review.ReopenedReview;
import com.neo4jlabs.nams.review.ReviewConfidenceBucket;
import com.neo4jlabs.nams.review.ReviewCounts;
import com.neo4jlabs.nams.review.ReviewDecision;
import com.neo4jlabs.nams.review.ReviewPage;
import com.neo4jlabs.nams.review.ReviewPair;
import com.neo4jlabs.nams.review.ReviewStats;
import com.neo4jlabs.nams.review.ReviewTypeConflict;
import com.neo4jlabs.nams.review.ReviewsClient;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** The review queue over the hosted REST API, whose answers name each field as the result records do. */
final class RestReviewsClient implements ReviewsClient {
    private static final int DEFAULT_LIMIT = 50;

    private final RestCalls rest;

    RestReviewsClient(RestCalls rest) {
        this.rest = rest;
    }

    @Override
    public CompletableFuture<ReviewPage> list(ListReviews request) {
        Objects.requireNonNull(request, "request");
        var query = new StringBuilder();
        var variables = new HashMap<String, Object>();
        request.getStatus().ifPresent(status -> {
            query.append("&status={status}");
            variables.put("status", status.wireValue());
        });
        request.getBand().ifPresent(band -> {
            query.append("&band={band}");
            variables.put("band", band.wireValue());
        });
        request.getLimit().ifPresent(limit -> {
            query.append("&limit={limit}");
            variables.put("limit", limit);
        });
        request.getOffset().ifPresent(offset -> {
            query.append("&offset={offset}");
            variables.put("offset", offset);
        });
        var path = "/reviews" + (query.isEmpty() ? "" : "?" + query.substring(1));
        int limit = request.getLimit().orElse(DEFAULT_LIMIT);
        return rest.get("listReviews", path, variables, PairsResponse.class, response -> {
            var pairs = RestCalls.nullToEmpty(response.pairs()).stream()
                    .map(WirePair::pair)
                    .toList();
            return new ReviewPage(pairs, pairs.size() >= limit);
        });
    }

    @Override
    public CompletableFuture<ReviewStats> getStats() {
        return rest.get(
                "getReviewStats",
                "/reviews/stats",
                Map.of(),
                StatsResponse.class,
                response -> new ReviewStats(
                        response.counts(), response.topTypeConflicts(), response.confidenceDistribution()));
    }

    @Override
    public CompletableFuture<ReviewDecision> decide(DecideReview request) {
        Objects.requireNonNull(request, "request");
        return rest.post(
                "decideReview",
                "/reviews/{pairId}/decision",
                Map.of("pairId", pairId(request.sourceId(), request.targetId())),
                new DecisionRequest(
                        request.sourceId(),
                        request.targetId(),
                        request.action().wireValue(),
                        request.mergeInto(),
                        request.resolvedType(),
                        request.skipReason()),
                ReviewDecision.class,
                decision -> decision);
    }

    @Override
    public CompletableFuture<ReopenedReview> reopen(UUID sourceId, UUID targetId) {
        Objects.requireNonNull(sourceId, "sourceId");
        Objects.requireNonNull(targetId, "targetId");
        return rest.post(
                "reopenReview",
                "/reviews/{pairId}/reopen",
                Map.of("pairId", pairId(sourceId, targetId)),
                new ReopenRequest(sourceId, targetId),
                ReopenedReview.class,
                reopened -> reopened);
    }

    /** The id that the service names the pair {@code sourceId} → {@code targetId} by. */
    static String pairId(UUID sourceId, UUID targetId) {
        try {
            var digest = MessageDigest.getInstance("SHA-256")
                    .digest((sourceId + "→" + targetId).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest, 0, 8);
        } catch (NoSuchAlgorithmException missing) {
            throw new IllegalStateException("every Java platform provides SHA-256", missing);
        }
    }

    private record PairsResponse(List<WirePair> pairs) {}

    private record WirePair(
            String pairId,
            UUID sourceId,
            String sourceName,
            String sourceType,
            UUID targetId,
            String targetName,
            String targetType,
            double confidence,
            String method,
            String evidence,
            String createdAt,
            String status,
            String reviewedAt,
            String reviewedBy,
            UUID mergedInto,
            int relatedPairs,
            int mergeRelCount) {
        ReviewPair pair() {
            return new ReviewPair(
                    pairId,
                    sourceId,
                    sourceName,
                    sourceType,
                    targetId,
                    targetName,
                    targetType,
                    confidence,
                    method,
                    evidence,
                    RestCalls.instant(createdAt),
                    status,
                    RestCalls.instant(reviewedAt),
                    reviewedBy,
                    mergedInto,
                    relatedPairs,
                    mergeRelCount);
        }
    }

    private record StatsResponse(
            ReviewCounts counts,
            List<ReviewTypeConflict> topTypeConflicts,
            List<ReviewConfidenceBucket> confidenceDistribution) {}

    private record DecisionRequest(
            UUID sourceId, UUID targetId, String action, UUID mergeInto, String resolvedType, String skipReason) {}

    private record ReopenRequest(UUID sourceId, UUID targetId) {}
}
