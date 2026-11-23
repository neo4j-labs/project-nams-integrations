using System.Text.Json.Serialization;

namespace Neo4j.Nams.Models;

/// <summary>
/// What <see cref="Reviews.ReviewsClient.DecideAsync"/> does with a pair. <see cref="Confirm"/> merges the source
/// into the target; <see cref="MergeInto"/> merges it into another entity instead; <see cref="Reject"/> records
/// that the two differ; <see cref="Skip"/> takes the pair out of the queue without a decision.
/// </summary>
public enum ReviewAction
{
    Confirm,
    Reject,
    MergeInto,
    Skip
}

/// <summary>
/// The part of the queue that <see cref="Reviews.ReviewsClient.ListAsync"/> reads: the pending pairs; the
/// confirmed, redirected and rejected ones; or those that a reviewer skipped.
/// </summary>
public enum ReviewListStatus
{
    Pending,
    Decided,
    Skipped
}

/// <summary>A band of the pending queue: the two entities have different types, or the same type.</summary>
public enum ReviewBand
{
    TypeConflict,
    Similarity
}

/// <summary>Two entities that the resolver proposed as one: the source, merged into the target on a confirm.</summary>
public class ReviewPair
{
    /// <summary>The first 8 bytes of sha256 of <c>&lt;SourceId&gt;→&lt;TargetId&gt;</c>, in hex.</summary>
    [JsonPropertyName("pair_id")] public string PairId { get; set; } = "";
    [JsonPropertyName("source_id")] public string SourceId { get; set; } = "";
    [JsonPropertyName("source_name")] public string SourceName { get; set; } = "";
    [JsonPropertyName("source_type")] public string SourceType { get; set; } = "";
    [JsonPropertyName("target_id")] public string TargetId { get; set; } = "";
    [JsonPropertyName("target_name")] public string TargetName { get; set; } = "";
    [JsonPropertyName("target_type")] public string TargetType { get; set; } = "";
    /// <summary>The resolver's match score, between 0 and 1.</summary>
    [JsonPropertyName("confidence")] public double Confidence { get; set; }
    [JsonPropertyName("method")] public string Method { get; set; } = "";
    /// <summary>Why the resolver matched them; for a skipped pair, the reason given with the skip.</summary>
    [JsonPropertyName("evidence")] public string? Evidence { get; set; }
    [JsonPropertyName("created_at")] public string CreatedAt { get; set; } = "";
    /// <summary>
    /// <c>pending</c>, <c>confirmed</c> (the source was merged into the target), <c>redirected</c> (it was merged
    /// into <see cref="MergedInto"/>, another entity), <c>rejected</c> or <c>skipped</c>.
    /// </summary>
    [JsonPropertyName("status")] public string? Status { get; set; }
    [JsonPropertyName("reviewed_at")] public string? ReviewedAt { get; set; }
    [JsonPropertyName("reviewed_by")] public string? ReviewedBy { get; set; }
    /// <summary>The entity that the source was merged into, on a confirmed or redirected pair.</summary>
    [JsonPropertyName("merged_into")] public string? MergedInto { get; set; }
    /// <summary>How many other pending pairs include the source or the target; 0 for a decided or skipped pair.</summary>
    [JsonPropertyName("related_pairs")] public int RelatedPairs { get; set; }
    /// <summary>How many relationships of the source a confirm moves onto the target; 0 for a decided or skipped pair.</summary>
    [JsonPropertyName("merge_rel_count")] public int MergeRelCount { get; set; }
}

/// <summary>One page of <see cref="Reviews.ReviewsClient.ListAsync"/>.</summary>
public class ReviewPage
{
    [JsonPropertyName("pairs")] public List<ReviewPair> Pairs { get; set; } = new();

    /// <summary>
    /// NAMS returned as many pairs as the limit (50 when none is given), so another page may follow. A decision
    /// takes a pair out of the pending queue, which moves the pairs after it forward.
    /// </summary>
    [JsonPropertyName("truncated")] public bool Truncated { get; set; }
}

/// <summary>The counts of the queue's pairs.</summary>
public class ReviewCounts
{
    [JsonPropertyName("pending")] public int Pending { get; set; }
    /// <summary>The confirmed and redirected pairs.</summary>
    [JsonPropertyName("confirmed")] public int Confirmed { get; set; }
    [JsonPropertyName("rejected")] public int Rejected { get; set; }
    [JsonPropertyName("skipped")] public int Skipped { get; set; }
    /// <summary>The pending pairs whose two entities have different types.</summary>
    [JsonPropertyName("pending_type_conflict")] public int PendingTypeConflict { get; set; }
    /// <summary>The pending pairs whose two entities have the same type.</summary>
    [JsonPropertyName("pending_similarity")] public int PendingSimilarity { get; set; }
}

/// <summary>The pending pairs of a source type and a target type.</summary>
public class ReviewTypeConflict
{
    [JsonPropertyName("source_type")] public string SourceType { get; set; } = "";
    [JsonPropertyName("target_type")] public string TargetType { get; set; } = "";
    [JsonPropertyName("count")] public int Count { get; set; }
}

/// <summary>The pending pairs whose confidence is at least <see cref="Threshold"/>.</summary>
public class ReviewConfidenceBucket
{
    [JsonPropertyName("threshold")] public double Threshold { get; set; }
    [JsonPropertyName("at_or_above")] public int AtOrAbove { get; set; }
}

/// <summary>The result of <see cref="Reviews.ReviewsClient.GetStatsAsync"/>.</summary>
public class ReviewStats
{
    [JsonPropertyName("counts")] public ReviewCounts Counts { get; set; } = new();
    /// <summary>The five most frequent conflicting type pairs of the pending queue, most frequent first.</summary>
    [JsonPropertyName("top_type_conflicts")] public List<ReviewTypeConflict> TopTypeConflicts { get; set; } = new();
    /// <summary>
    /// The pending pairs at the thresholds 0.99, 0.95, 0.9, 0.85, 0.8, 0.7 and 0.5; empty when no pair is pending.
    /// </summary>
    [JsonPropertyName("confidence_distribution")] public List<ReviewConfidenceBucket> ConfidenceDistribution { get; set; } = new();
}

/// <summary>The result of <see cref="Reviews.ReviewsClient.DecideAsync"/>.</summary>
public class ReviewDecision
{
    /// <summary><c>confirmed</c>, <c>redirected</c>, <c>rejected</c> or <c>skipped</c>.</summary>
    [JsonPropertyName("status")] public string Status { get; set; } = "";
    [JsonPropertyName("source_id")] public string SourceId { get; set; } = "";
    [JsonPropertyName("target_id")] public string TargetId { get; set; } = "";
    /// <summary>The entity that the source was merged into; only when confirmed or redirected.</summary>
    [JsonPropertyName("merged_into")] public string? MergedInto { get; set; }
    /// <summary>The type sent with the decision, empty when none was; only when confirmed or redirected.</summary>
    [JsonPropertyName("resolved_type")] public string? ResolvedType { get; set; }
    [JsonPropertyName("reviewed_by")] public string? ReviewedBy { get; set; }
}

/// <summary>The result of <see cref="Reviews.ReviewsClient.ReopenAsync"/>.</summary>
public class ReopenedReview
{
    /// <summary><c>pending</c>: the pair is pending again, or already was.</summary>
    [JsonPropertyName("status")] public string Status { get; set; } = "";
    [JsonPropertyName("source_id")] public string SourceId { get; set; } = "";
    [JsonPropertyName("target_id")] public string TargetId { get; set; } = "";
    /// <summary>The pair was confirmed or redirected, and NAMS reversed its merge.</summary>
    [JsonPropertyName("reversed_merge")] public bool ReversedMerge { get; set; }
}
