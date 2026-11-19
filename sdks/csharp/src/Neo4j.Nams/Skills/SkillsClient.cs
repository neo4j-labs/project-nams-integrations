using System.Text.Json;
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
/// The pinned spec declares each Skills response as an open object, with no
/// fields, so each method returns the JSON object as NAMS sends it.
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
    public Task<JsonElement> GetCapabilitiesAsync(CancellationToken ct = default) =>
        CallAsync("get_skill_capabilities", new(), ct);

    /// <summary>
    /// Starts distilling a skill from <paramref name="scope"/>. NAMS answers at
    /// once with the <c>runId</c> to follow with <see cref="GetRunAsync"/>. The
    /// same scope and skill sent again within two minutes, while that run is in
    /// flight, return that run with <c>deduplicated</c>.
    /// </summary>
    /// <param name="nameHint">A suggested name for the skill.</param>
    /// <param name="skillId">Distills a new version of this skill instead of a new skill.</param>
    /// <param name="procedureFormat">Overrides the procedure format of the run.</param>
    public Task<JsonElement> GenerateAsync(SkillScope scope, string? nameHint = null, string? skillId = null,
        SkillProcedureFormat? procedureFormat = null, CancellationToken ct = default) =>
        CallAsync("generate_skill", new()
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
    public Task<JsonElement> GetRunAsync(string runId, CancellationToken ct = default) =>
        CallAsync("get_skill_run", new() { ["run_id"] = runId }, ct);

    /// <summary>The workspace's skills, each with a summary of its latest version, under <c>skills</c>.</summary>
    public Task<JsonElement> ListAsync(CancellationToken ct = default) =>
        CallAsync("list_skills", new(), ct);

    /// <summary>
    /// A skill (<c>skill</c>, with the <c>SKILL.md</c> of its served version), its
    /// <c>versions</c>, and the <c>steps</c> of its served version.
    /// </summary>
    public Task<JsonElement> GetAsync(string skillId, CancellationToken ct = default) =>
        CallAsync("get_skill", new() { ["skill_id"] = skillId }, ct);

    /// <summary>
    /// Approves or rejects the latest version of a skill, which must be pending
    /// review: a second decision fails with HTTP 409. An approved version can be
    /// published; a rejected skill returns to draft.
    /// </summary>
    /// <param name="feedback">Kept with the version.</param>
    public Task<JsonElement> ReviewAsync(string skillId, SkillReviewDecision decision, string? feedback = null,
        CancellationToken ct = default) =>
        CallAsync("review_skill", new()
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
    public Task<JsonElement> PublishAsync(string skillId, CancellationToken ct = default) =>
        CallAsync("publish_skill", new() { ["skill_id"] = skillId }, ct);

    /// <summary>
    /// Deletes a skill with all its versions; the memory it came from stays. NAMS
    /// refuses with HTTP 409 while another skill calls it or a run for it is in
    /// flight.
    /// </summary>
    public Task<JsonElement> DeleteAsync(string skillId, CancellationToken ct = default) =>
        CallAsync("delete_skill", new() { ["skill_id"] = skillId }, ct);

    /// <summary>
    /// The workspace's published skills as an agentskills.io discovery list: each
    /// with its served version, digest, whether it is attested, and its download
    /// path.
    /// </summary>
    public Task<JsonElement> ListPublishedAsync(CancellationToken ct = default) =>
        CallAsync("list_published_skills", new(), ct);

    /// <summary>
    /// The skill's package as zip bytes: <c>SKILL.md</c>, <c>references/*.md</c> and
    /// <c>provenance.json</c>, and <c>attestation.jws</c> when the version was signed.
    /// </summary>
    /// <param name="version">A version id; null reads the served version: the published one, else the latest.</param>
    public async Task<byte[]> DownloadAsync(string skillId, string? version = null, CancellationToken ct = default) =>
        await _transport.RequestAsync<byte[]>("download_skill", VersionParams(skillId, version), ct) ?? [];

    /// <summary>
    /// Whether a version's attestation verifies and binds its current digest:
    /// <c>verified</c>, and a <c>reason</c> when it does not.
    /// </summary>
    /// <param name="version">A version id; null reads the served version: the published one, else the latest.</param>
    public Task<JsonElement> VerifyAsync(string skillId, string? version = null, CancellationToken ct = default) =>
        CallAsync("verify_skill", VersionParams(skillId, version), ct);

    /// <summary>Each claim and step of a version with the decisions, entities and messages that ground it.</summary>
    /// <param name="version">A version id; null reads the served version: the published one, else the latest.</param>
    public Task<JsonElement> ExplainProvenanceAsync(string skillId, string? version = null, CancellationToken ct = default) =>
        CallAsync("explain_skill_provenance", VersionParams(skillId, version), ct);

    /// <summary>
    /// A version's provenance checked against the memory now: the claims and steps
    /// whose sources were deleted or merged, a sign to distill it again.
    /// </summary>
    /// <param name="version">A version id; null reads the served version: the published one, else the latest.</param>
    public Task<JsonElement> GetDriftAsync(string skillId, string? version = null, CancellationToken ct = default) =>
        CallAsync("get_skill_drift", VersionParams(skillId, version), ct);

    /// <summary>
    /// An audit of the workspace's skills: ungrounded steps, published skills with
    /// no validation, skills that share sources (<c>reuseCandidates</c>) or nearly
    /// all of them (<c>duplicateSkills</c>), and the drifted ones.
    /// </summary>
    public Task<JsonElement> GetGovernanceAsync(CancellationToken ct = default) =>
        CallAsync("get_skill_governance", new(), ct);

    private static Dictionary<string, object?> VersionParams(string skillId, string? version) =>
        new() { ["skill_id"] = skillId, ["version"] = version };

    private async Task<JsonElement> CallAsync(string method, Dictionary<string, object?> parameters, CancellationToken ct) =>
        await _transport.RequestAsync<JsonElement>(method, parameters, ct);
}
