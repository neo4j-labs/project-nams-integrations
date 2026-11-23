using System.Security.Cryptography;
using System.Text;
using Neo4j.Nams.Models;
using Neo4j.Nams.ShortTerm;
using Neo4j.Nams.Transport;

namespace Neo4j.Nams.Reviews;

/// <summary>
/// The entity-resolution review queue: the pairs of entities that NAMS's resolver found alike but not alike enough
/// to merge on its own. Hosted service only: on the bridge transport each method throws
/// <see cref="NotSupportedException"/> before any request.
/// </summary>
/// <remarks>
/// The queue spans every user's memory in the workspace. It lists a pending pair only while its two entities share
/// a neighbouring entity.
/// </remarks>
public class ReviewsClient
{
    private readonly ITransport _transport;

    internal ReviewsClient(ITransport transport) { _transport = transport; }

    /// <summary>
    /// One page of the review queue: the pending pairs (NAMS's default <paramref name="status"/>), or those decided or
    /// skipped. Pending pairs come highest confidence first, or grouped by conflicting type pair for
    /// <see cref="ReviewBand.TypeConflict"/>; decided and skipped pairs come newest decision first. Needs the
    /// <c>entities:read</c> scope.
    /// </summary>
    /// <param name="band">Keeps one band of the pending queue; NAMS ignores it for decided and skipped pairs.</param>
    /// <param name="limit">The page size, 1 to 200; NAMS's default is 50.</param>
    /// <param name="offset">The pairs to skip.</param>
    public Task<ReviewPage> ListAsync(ReviewListStatus? status = null, ReviewBand? band = null, int? limit = null,
        int? offset = null, CancellationToken ct = default) =>
        CallAsync<ReviewPage>("list_reviews", new()
        {
            ["status"] = status?.ToWireString(),
            ["band"] = band?.ToWireString(),
            ["limit"] = limit,
            ["offset"] = offset,
        }, ct);

    /// <summary>The queue's counts, its most frequent type conflicts and its confidence distribution. Needs the <c>entities:read</c> scope.</summary>
    public Task<ReviewStats> GetStatsAsync(CancellationToken ct = default) =>
        CallAsync<ReviewStats>("get_review_stats", new(), ct);

    /// <summary>
    /// Decides the pending pair <paramref name="sourceId"/> → <paramref name="targetId"/>, as <see cref="ReviewPair"/>
    /// names it. A confirm or a merge into another entity merges the source away, and moves the source's other pending
    /// pairs onto the entity it was merged into. NAMS answers HTTP 409 for a pair that is not pending, and 422
    /// (<c>cross_user_merge</c>) for a merge of two users' entities. Needs the <c>entities:write</c> scope.
    /// </summary>
    /// <param name="mergeInto">With <see cref="ReviewAction.MergeInto"/>: the entity to merge the source into; NAMS reads none as the target.</param>
    /// <param name="resolvedType">
    /// With <see cref="ReviewAction.Confirm"/>, or <see cref="ReviewAction.MergeInto"/> onto the target: the type that
    /// the merged entity gets, the source's or the target's. <see cref="ReopenAsync"/> restores the type.
    /// </param>
    /// <param name="skipReason">With <see cref="ReviewAction.Skip"/>: why the pair was skipped, which a list of skipped pairs reads as its <see cref="ReviewPair.Evidence"/>.</param>
    public Task<ReviewDecision> DecideAsync(string sourceId, string targetId, ReviewAction action, string? mergeInto = null,
        string? resolvedType = null, string? skipReason = null, CancellationToken ct = default) =>
        CallAsync<ReviewDecision>("decide_review", new()
        {
            ["pair_id"] = PairId(sourceId, targetId),
            ["source_id"] = sourceId,
            ["target_id"] = targetId,
            ["action"] = action.ToWireString(),
            ["merge_into"] = mergeInto,
            ["resolved_type"] = resolvedType,
            ["skip_reason"] = skipReason,
        }, ct);

    /// <summary>
    /// Puts the pair <paramref name="sourceId"/> → <paramref name="targetId"/> back in the queue, reversing its merge
    /// and any type it set; a pending pair stays as it is. NAMS answers HTTP 404 for a pair it does not have, and 409
    /// when the source has since been merged into another entity or the target's type has changed. Needs the
    /// <c>entities:write</c> scope.
    /// </summary>
    public Task<ReopenedReview> ReopenAsync(string sourceId, string targetId, CancellationToken ct = default) =>
        CallAsync<ReopenedReview>("reopen_review", new()
        {
            ["pair_id"] = PairId(sourceId, targetId),
            ["source_id"] = sourceId,
            ["target_id"] = targetId,
        }, ct);

    /// <summary>The id that NAMS names the pair <paramref name="sourceId"/> → <paramref name="targetId"/> by.</summary>
    private static string PairId(string sourceId, string targetId) =>
        Convert.ToHexString(SHA256.HashData(Encoding.UTF8.GetBytes($"{sourceId}\u2192{targetId}")), 0, 8).ToLowerInvariant();

    private async Task<T> CallAsync<T>(string method, Dictionary<string, object?> parameters, CancellationToken ct)
        where T : new() =>
        await _transport.RequestAsync<T>(method, parameters, ct) ?? new T();
}
