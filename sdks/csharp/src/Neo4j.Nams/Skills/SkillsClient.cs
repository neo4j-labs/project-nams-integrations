using Neo4j.Nams.Models;
using Neo4j.Nams.ShortTerm;
using Neo4j.Nams.Transport;

namespace Neo4j.Nams.Skills;

/// <summary>
/// The skills that NAMS distills from a workspace's memory: procedures grounded
/// in the reasoning, messages and entities they came from, served as
/// agentskills.io <c>SKILL.md</c> packages once a person approves and publishes
/// them. Hosted service only: on the bridge transport each method throws
/// <see cref="NotSupportedException"/> before any request.
/// </summary>
/// <remarks>
/// Each result has the properties that the pinned spec declares; one that NAMS
/// sends as null is null.
/// </remarks>
public class SkillsClient
{
    private readonly ITransport _transport;

    internal SkillsClient(ITransport transport) { _transport = transport; }

    /// <summary>
    /// The skill features that this NAMS enables (<c>distillation</c>,
    /// <c>composition</c>, <c>autosuggest</c>, <c>attestationConfigured</c>) and the
    /// publish thresholds (<c>groundingThreshold</c>, <c>coverageThreshold</c>). A
    /// call to a feature that is off fails with HTTP 501.
    /// </summary>
    public Task<SkillCapabilities> GetCapabilitiesAsync(CancellationToken ct = default) =>
        CallAsync<SkillCapabilities>("get_skill_capabilities", new(), ct);

    /// <summary>
    /// Starts distilling a skill from <paramref name="scope"/>. NAMS answers at
    /// once with the run to follow with <see cref="GetRunAsync"/>. The
    /// same scope and skill sent again within two minutes, while that run is in
    /// flight, return that run with <see cref="GenerateSkillResult.Deduplicated"/>.
    /// </summary>
    /// <param name="nameHint">A suggested name for the skill.</param>
    /// <param name="skillId">Distills a new version of this skill instead of a new skill.</param>
    /// <param name="procedureFormat">Overrides the procedure format of the run.</param>
    public Task<GenerateSkillResult> GenerateAsync(SkillScope scope, string? nameHint = null, string? skillId = null,
        SkillProcedureFormat? procedureFormat = null, CancellationToken ct = default) =>
        CallAsync<GenerateSkillResult>("generate_skill", new()
        {
            ["scope"] = new Dictionary<string, object?>
            {
                ["type"] = scope.Type.ToWireString(),
                ["user_id"] = scope.UserId,
                ["conversation_ids"] = scope.ConversationIds,
                ["trace_ids"] = scope.TraceIds,
                ["entity_id"] = scope.EntityId,
                ["ontology_class"] = scope.OntologyClass,
                ["from"] = scope.From,
                ["to"] = scope.To,
                ["focus_entity_ids"] = scope.FocusEntityIds,
            },
            ["name_hint"] = nameHint,
            ["skill_id"] = skillId,
            ["procedure_format"] = procedureFormat?.ToWireString(),
        }, ct);

    /// <summary>
    /// A distillation run: its <c>status</c> (<c>queued</c>, then the stage it is
    /// in, then <c>succeeded</c> or <c>failed</c>), its <c>progress</c>, and once it
    /// succeeds its scores and the <c>skillId</c> and <c>skillVersionId</c> it made.
    /// </summary>
    public Task<SkillRun> GetRunAsync(string runId, CancellationToken ct = default) =>
        CallAsync<SkillRun>("get_skill_run", new() { ["run_id"] = runId }, ct);

    /// <summary>The workspace's skills, each with a summary of its latest version, the most recently updated first.</summary>
    public async Task<List<SkillSummary>> ListAsync(CancellationToken ct = default) =>
        await _transport.RequestAsync<List<SkillSummary>>("list_skills", new(), ct) ?? new List<SkillSummary>();

    /// <summary>
    /// A skill (<c>skill</c>, with the <c>SKILL.md</c> of its served version), its
    /// <c>versions</c>, and the <c>steps</c> of its served version.
    /// </summary>
    public Task<SkillDetail> GetAsync(string skillId, CancellationToken ct = default) =>
        CallAsync<SkillDetail>("get_skill", new() { ["skill_id"] = skillId }, ct);

    /// <summary>
    /// Approves or rejects the latest version of a skill, which must be pending
    /// review: a second decision fails with HTTP 409. An approved version can be
    /// published; a rejected skill returns to draft.
    /// </summary>
    /// <param name="feedback">Kept with the version.</param>
    public Task<ReviewSkillResult> ReviewAsync(string skillId, SkillReviewDecision decision, string? feedback = null,
        CancellationToken ct = default) =>
        CallAsync<ReviewSkillResult>("review_skill", new()
        {
            ["skill_id"] = skillId,
            ["decision"] = decision.ToWireString(),
            ["feedback"] = feedback,
        }, ct);

    /// <summary>
    /// Publishes the latest version of a skill, which must be approved, as must
    /// every skill that it calls (HTTP 409 otherwise). NAMS signs it when it has
    /// an attestation key.
    /// </summary>
    public Task<PublishSkillResult> PublishAsync(string skillId, CancellationToken ct = default) =>
        CallAsync<PublishSkillResult>("publish_skill", new() { ["skill_id"] = skillId }, ct);

    /// <summary>
    /// Deletes a skill with all its versions; the memory it came from stays. NAMS
    /// refuses with HTTP 409 while another skill calls it or a run for it is in
    /// flight.
    /// </summary>
    public Task<DeleteSkillResult> DeleteAsync(string skillId, CancellationToken ct = default) =>
        CallAsync<DeleteSkillResult>("delete_skill", new() { ["skill_id"] = skillId }, ct);

    /// <summary>
    /// The workspace's published skills as an agentskills.io discovery list: each
    /// with its served version, digest, whether it is attested, and its download
    /// path.
    /// </summary>
    public Task<PublishedSkills> ListPublishedAsync(CancellationToken ct = default) =>
        CallAsync<PublishedSkills>("list_published_skills", new(), ct);

    /// <summary>
    /// The skill's package as zip bytes: <c>SKILL.md</c>, <c>references/*.md</c> and
    /// <c>provenance.json</c>, and <c>attestation.jws</c> when the version was signed.
    /// </summary>
    /// <param name="version">A version id; null reads the served version: the published one, else the latest.</param>
    public async Task<byte[]> DownloadAsync(string skillId, string? version = null, CancellationToken ct = default) =>
        await _transport.RequestAsync<byte[]>("download_skill", VersionParams(skillId, version), ct) ?? [];

    /// <summary>
    /// Whether a version's attestation verifies and binds its current digest:
    /// <see cref="SkillVerification.Verified"/>, and a <see cref="SkillVerification.Reason"/> when it does not.
    /// </summary>
    /// <param name="version">A version id; null reads the served version: the published one, else the latest.</param>
    public Task<SkillVerification> VerifyAsync(string skillId, string? version = null, CancellationToken ct = default) =>
        CallAsync<SkillVerification>("verify_skill", VersionParams(skillId, version), ct);

    /// <summary>Each claim and step of a version with the decisions, entities and messages that ground it.</summary>
    /// <param name="version">A version id; null reads the served version: the published one, else the latest.</param>
    public Task<SkillProvenance> ExplainProvenanceAsync(string skillId, string? version = null, CancellationToken ct = default) =>
        CallAsync<SkillProvenance>("explain_skill_provenance", VersionParams(skillId, version), ct);

    /// <summary>
    /// A version's provenance checked against the memory now: the claims and steps
    /// whose sources were deleted or merged, a sign to distill it again.
    /// </summary>
    /// <param name="version">A version id; null reads the served version: the published one, else the latest.</param>
    public Task<SkillDriftReport> GetDriftAsync(string skillId, string? version = null, CancellationToken ct = default) =>
        CallAsync<SkillDriftReport>("get_skill_drift", VersionParams(skillId, version), ct);

    /// <summary>
    /// An audit of the workspace's skills: ungrounded steps, published skills with
    /// no validation, skills that share sources (<see cref="SkillGovernance.ReuseCandidates"/>)
    /// or nearly all of them (<see cref="SkillGovernance.DuplicateSkills"/>), and the drifted ones.
    /// </summary>
    public Task<SkillGovernance> GetGovernanceAsync(CancellationToken ct = default) =>
        CallAsync<SkillGovernance>("get_skill_governance", new(), ct);

    /// <summary>
    /// Checks an edit of a skill's procedure against its graph, and returns the steps with the edit applied,
    /// without changing the skill.
    /// </summary>
    /// <param name="version">A version id; null edits the served version.</param>
    public Task<SkillEditPreview> PreviewEditAsync(string skillId, IReadOnlyList<SkillEditOp> ops, string? version = null,
        CancellationToken ct = default) =>
        CallAsync<SkillEditPreview>("preview_skill_edit", EditParams(skillId, ops, version), ct);

    /// <summary>
    /// Checks an edit again and queues a run that applies it as a new version for review; the published version
    /// serves until that one is published. NAMS refuses an empty or invalid edit with HTTP 400.
    /// </summary>
    /// <param name="version">A version id; null edits the served version.</param>
    public Task<SkillRunStarted> CommitEditAsync(string skillId, IReadOnlyList<SkillEditOp> ops, string? version = null,
        CancellationToken ct = default) =>
        CallAsync<SkillRunStarted>("commit_skill_edit", EditParams(skillId, ops, version), ct);

    /// <summary>
    /// Queues a run that lifts steps of the served version, none of them a call step, into a new sub-procedure
    /// skill, which the parent then calls. NAMS answers HTTP 501 when composition is off.
    /// </summary>
    /// <param name="name">A name for the new sub-procedure skill.</param>
    public Task<ExtractSubprocedureResult> ExtractSubprocedureAsync(string skillId, IReadOnlyList<string> stepIds,
        string? name = null, CancellationToken ct = default) =>
        CallAsync<ExtractSubprocedureResult>("extract_skill_subprocedure", new()
        {
            ["skill_id"] = skillId,
            ["step_ids"] = stepIds,
            ["name"] = name,
        }, ct);

    private static Dictionary<string, object?> EditParams(string skillId, IReadOnlyList<SkillEditOp> ops, string? version) =>
        new()
        {
            ["skill_id"] = skillId,
            ["ops"] = ops.Select(op => (object?)new Dictionary<string, object?>
            {
                ["op"] = op.Op.ToWireString(),
                ["step_id"] = op.StepId,
                ["position"] = op.Position,
                ["kind"] = op.Kind,
                ["criterion"] = op.Criterion,
            }).ToList(),
            ["version"] = version,
        };

    private static Dictionary<string, object?> VersionParams(string skillId, string? version) =>
        new() { ["skill_id"] = skillId, ["version"] = version };

    private async Task<T> CallAsync<T>(string method, Dictionary<string, object?> parameters, CancellationToken ct)
        where T : new() =>
        await _transport.RequestAsync<T>(method, parameters, ct) ?? new T();
}
