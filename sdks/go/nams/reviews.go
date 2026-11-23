package nams

import (
	"context"
	"crypto/sha256"
	"encoding/hex"
)

// ReviewsClient works the entity-resolution review queue: the pairs of
// entities that NAMS's resolver found alike but not alike enough to merge on
// its own. REST only: on the bridge transport each method returns a
// *NotSupportedError before any request.
//
// The queue spans every user's memory in the workspace. It lists a pending
// pair only while its two entities share a neighbouring entity.
type ReviewsClient struct {
	transport Transport
}

// ReviewAction is what Decide does with a pair.
type ReviewAction string

// The review actions. ReviewConfirm merges the source into the target;
// ReviewMergeInto merges it into the entity of WithMergeInto instead;
// ReviewReject records that the two differ; ReviewSkip takes the pair out of
// the queue without a decision.
const (
	ReviewConfirm   ReviewAction = "confirm"
	ReviewReject    ReviewAction = "reject"
	ReviewMergeInto ReviewAction = "merge_into"
	ReviewSkip      ReviewAction = "skip"
)

// ReviewListStatus is the part of the queue that List reads.
type ReviewListStatus string

// The parts of the queue: the pending pairs; the confirmed, redirected and
// rejected ones; and those that a reviewer skipped.
const (
	ReviewsPending ReviewListStatus = "pending"
	ReviewsDecided ReviewListStatus = "decided"
	ReviewsSkipped ReviewListStatus = "skipped"
)

// ReviewBand is a band of the pending queue.
type ReviewBand string

// The bands: the two entities have different types, or the same type.
const (
	ReviewBandTypeConflict ReviewBand = "type_conflict"
	ReviewBandSimilarity   ReviewBand = "similarity"
)

// ReviewPairStatus is where a pair stands.
type ReviewPairStatus string

// The pair statuses. ReviewPairConfirmed: the source was merged into the
// target; ReviewPairRedirected: it was merged into MergedInto, another
// entity.
const (
	ReviewPairPending    ReviewPairStatus = "pending"
	ReviewPairConfirmed  ReviewPairStatus = "confirmed"
	ReviewPairRedirected ReviewPairStatus = "redirected"
	ReviewPairRejected   ReviewPairStatus = "rejected"
	ReviewPairSkipped    ReviewPairStatus = "skipped"
)

// ReviewPair is two entities that the resolver proposed as one: the source,
// merged into the target on a confirm.
type ReviewPair struct {
	// PairID is the first 8 bytes of sha256 of "<SourceID>→<TargetID>", in hex.
	PairID     string `json:"pair_id"`
	SourceID   string `json:"source_id"`
	SourceName string `json:"source_name"`
	SourceType string `json:"source_type"`
	TargetID   string `json:"target_id"`
	TargetName string `json:"target_name"`
	TargetType string `json:"target_type"`
	// Confidence is the resolver's match score, between 0 and 1.
	Confidence float64 `json:"confidence"`
	Method     string  `json:"method"`
	// Evidence is why the resolver matched them; for a skipped pair, the
	// reason given with the skip.
	Evidence   string           `json:"evidence,omitempty"`
	CreatedAt  FlexTime         `json:"created_at"`
	Status     ReviewPairStatus `json:"status,omitempty"`
	ReviewedAt *FlexTime        `json:"reviewed_at,omitempty"`
	ReviewedBy string           `json:"reviewed_by,omitempty"`
	// MergedInto is the entity that the source was merged into, on a
	// confirmed or redirected pair.
	MergedInto string `json:"merged_into,omitempty"`
	// RelatedPairs is how many other pending pairs include the source or the
	// target; 0 for a decided or skipped pair.
	RelatedPairs int `json:"related_pairs"`
	// MergeRelCount is how many relationships of the source a confirm moves
	// onto the target; 0 for a decided or skipped pair.
	MergeRelCount int `json:"merge_rel_count"`
}

// ReviewPage is one page of List.
type ReviewPage struct {
	Pairs []ReviewPair `json:"pairs"`
	// Truncated is set when NAMS returned as many pairs as the limit (50 when
	// none is given), so another page may follow. A decision takes a pair out
	// of the pending queue, which moves the pairs after it forward.
	Truncated bool `json:"truncated"`
}

// ReviewCounts counts the queue's pairs.
type ReviewCounts struct {
	Pending int `json:"pending"`
	// Confirmed counts the confirmed and redirected pairs.
	Confirmed int `json:"confirmed"`
	Rejected  int `json:"rejected"`
	Skipped   int `json:"skipped"`
	// PendingTypeConflict counts the pending pairs whose two entities have
	// different types, and PendingSimilarity those of the same type.
	PendingTypeConflict int `json:"pending_type_conflict"`
	PendingSimilarity   int `json:"pending_similarity"`
}

// ReviewTypeConflict counts the pending pairs of a source type and a target type.
type ReviewTypeConflict struct {
	SourceType string `json:"source_type"`
	TargetType string `json:"target_type"`
	Count      int    `json:"count"`
}

// ReviewConfidenceBucket counts the pending pairs whose confidence is at least
// Threshold.
type ReviewConfidenceBucket struct {
	Threshold float64 `json:"threshold"`
	AtOrAbove int     `json:"at_or_above"`
}

// ReviewStats is the result of GetStats.
type ReviewStats struct {
	Counts ReviewCounts `json:"counts"`
	// TopTypeConflicts are the five most frequent conflicting type pairs of
	// the pending queue, most frequent first.
	TopTypeConflicts []ReviewTypeConflict `json:"top_type_conflicts"`
	// ConfidenceDistribution counts the pending pairs at the thresholds 0.99,
	// 0.95, 0.9, 0.85, 0.8, 0.7 and 0.5; it is empty when no pair is pending.
	ConfidenceDistribution []ReviewConfidenceBucket `json:"confidence_distribution"`
}

// ReviewDecision is the result of Decide.
type ReviewDecision struct {
	Status   ReviewPairStatus `json:"status"`
	SourceID string           `json:"source_id"`
	TargetID string           `json:"target_id"`
	// MergedInto and ResolvedType are set only when the pair was confirmed or
	// redirected; ResolvedType is empty when none was sent.
	MergedInto   string `json:"merged_into,omitempty"`
	ResolvedType string `json:"resolved_type,omitempty"`
	ReviewedBy   string `json:"reviewed_by,omitempty"`
}

// ReopenedReview is the result of Reopen.
type ReopenedReview struct {
	// Status is ReviewPairPending: the pair is pending again, or already was.
	Status   ReviewPairStatus `json:"status"`
	SourceID string           `json:"source_id"`
	TargetID string           `json:"target_id"`
	// ReversedMerge is set when the pair was confirmed or redirected, and
	// NAMS reversed its merge.
	ReversedMerge bool `json:"reversed_merge"`
}

// ListReviewsOption configures List.
type ListReviewsOption func(*listReviewsParams)

type listReviewsParams struct {
	status        ReviewListStatus
	band          ReviewBand
	limit, offset *int
}

// WithReviewStatus reads that part of the queue; NAMS's default is
// ReviewsPending.
func WithReviewStatus(status ReviewListStatus) ListReviewsOption {
	return func(p *listReviewsParams) { p.status = status }
}

// WithReviewBand keeps one band of the pending queue; NAMS ignores it for
// ReviewsDecided and ReviewsSkipped.
func WithReviewBand(band ReviewBand) ListReviewsOption {
	return func(p *listReviewsParams) { p.band = band }
}

// WithReviewLimit sets the page size, 1 to 200; NAMS's default is 50.
func WithReviewLimit(n int) ListReviewsOption {
	return func(p *listReviewsParams) { p.limit = &n }
}

// WithReviewOffset skips that many pairs.
func WithReviewOffset(n int) ListReviewsOption {
	return func(p *listReviewsParams) { p.offset = &n }
}

// List reads one page of the review queue: the pending pairs, or those
// decided or skipped. Pending pairs come highest confidence first, or grouped
// by conflicting type pair for ReviewBandTypeConflict; decided and skipped
// pairs come newest decision first. Needs the entities:read scope.
func (r *ReviewsClient) List(ctx context.Context, opts ...ListReviewsOption) (*ReviewPage, error) {
	var o listReviewsParams
	for _, opt := range opts {
		opt(&o)
	}
	params := map[string]any{}
	if o.status != "" {
		params["status"] = o.status
	}
	if o.band != "" {
		params["band"] = o.band
	}
	if o.limit != nil {
		params["limit"] = *o.limit
	}
	if o.offset != nil {
		params["offset"] = *o.offset
	}
	return call[ReviewPage](ctx, r.transport, "list_reviews", params)
}

// GetStats reads the queue's counts, its most frequent type conflicts and its
// confidence distribution. Needs the entities:read scope.
func (r *ReviewsClient) GetStats(ctx context.Context) (*ReviewStats, error) {
	return call[ReviewStats](ctx, r.transport, "get_review_stats", map[string]any{})
}

// DecideReviewOption configures Decide.
type DecideReviewOption func(*decideReviewParams)

type decideReviewParams struct{ mergeInto, resolvedType, skipReason string }

// WithMergeInto names, with ReviewMergeInto, the entity to merge the source
// into; NAMS reads none as the target.
func WithMergeInto(entityID string) DecideReviewOption {
	return func(p *decideReviewParams) { p.mergeInto = entityID }
}

// WithResolvedType sets, with ReviewConfirm or ReviewMergeInto onto the
// target, the type that the merged entity gets: the source's or the target's.
// Reopen restores the type.
func WithResolvedType(entityType string) DecideReviewOption {
	return func(p *decideReviewParams) { p.resolvedType = entityType }
}

// WithSkipReason gives, with ReviewSkip, why the pair was skipped, which a
// list of skipped pairs reads as its Evidence.
func WithSkipReason(reason string) DecideReviewOption {
	return func(p *decideReviewParams) { p.skipReason = reason }
}

// Decide decides the pending pair sourceID → targetID, as ReviewPair names
// it. A confirm or a merge_into merges the source away, and moves the
// source's other pending pairs onto the entity it was merged into. NAMS
// answers HTTP 409 for a pair that is not pending, and 422
// (cross_user_merge) for a merge of two users' entities. Needs the
// entities:write scope.
func (r *ReviewsClient) Decide(ctx context.Context, sourceID, targetID string, action ReviewAction, opts ...DecideReviewOption) (*ReviewDecision, error) {
	params := map[string]any{
		"pair_id":   pairID(sourceID, targetID),
		"source_id": sourceID,
		"target_id": targetID,
		"action":    action,
	}
	var o decideReviewParams
	for _, opt := range opts {
		opt(&o)
	}
	for name, value := range map[string]string{
		"merge_into": o.mergeInto, "resolved_type": o.resolvedType, "skip_reason": o.skipReason,
	} {
		if value != "" {
			params[name] = value
		}
	}
	return call[ReviewDecision](ctx, r.transport, "decide_review", params)
}

// Reopen puts the pair sourceID → targetID back in the queue, reversing its
// merge and any type it set; a pending pair stays as it is. NAMS answers HTTP
// 404 for a pair it does not have, and 409 when the source has since been
// merged into another entity or the target's type has changed. Needs the
// entities:write scope.
func (r *ReviewsClient) Reopen(ctx context.Context, sourceID, targetID string) (*ReopenedReview, error) {
	return call[ReopenedReview](ctx, r.transport, "reopen_review", map[string]any{
		"pair_id":   pairID(sourceID, targetID),
		"source_id": sourceID,
		"target_id": targetID,
	})
}

// pairID is the id that NAMS names the pair sourceID → targetID by.
func pairID(sourceID, targetID string) string {
	sum := sha256.Sum256([]byte(sourceID + "→" + targetID))
	return hex.EncodeToString(sum[:8])
}
