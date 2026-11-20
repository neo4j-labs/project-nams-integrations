package com.neo4jlabs.nams.skill;

import com.neo4jlabs.nams.MemoryClient;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * The Skills that the service distills from a workspace's memory. Obtained from {@link MemoryClient#skills()}. The
 * operations are hosted-only: on the bridge transport they fail with
 * {@link com.neo4jlabs.nams.exception.NotSupportedException} before any request.
 *
 * <p>Each result has the fields that the pinned spec declares for its response, under the service's names. A value
 * that the service sends as null is null, and a list that it leaves out or sends as null is empty.
 */
public interface SkillsClient {
    /**
     * Reads which Skill features the service enables ({@code distillation}, {@code composition},
     * {@code autosuggest}, {@code attestationConfigured}) and its publish thresholds ({@code groundingThreshold},
     * {@code coverageThreshold}). A call to a feature that is off fails with HTTP 501.
     *
     * @return a future containing the capabilities
     */
    CompletableFuture<SkillCapabilities> getCapabilities();

    /**
     * Starts distilling a new Skill from a scope. Delegates to {@link #generate(GenerateSkill)}.
     *
     * @param scope the memory to distill
     * @return a future containing the run to read with {@link #getRun(String)}
     * @throws NullPointerException if {@code scope} is null
     */
    default CompletableFuture<GenerateSkillResult> generate(SkillScope scope) {
        return generate(new GenerateSkill(scope));
    }

    /**
     * Starts distilling a Skill. The service answers at once with the {@code runId} to read with
     * {@link #getRun(String)}; the same scope and Skill sent again within two minutes, while that run is in flight,
     * return that run with {@code deduplicated}.
     *
     * @param request the scope, and the optional name hint, Skill, and procedure format
     * @return a future containing the run
     * @throws NullPointerException if {@code request} is null
     */
    CompletableFuture<GenerateSkillResult> generate(GenerateSkill request);

    /**
     * Reads a distillation run: its {@code status} ({@code queued}, then the stage it is in, then
     * {@code succeeded} or {@code failed}), its {@code progress}, and once it succeeds its scores and the
     * {@code skillId} and {@code skillVersionId} it made.
     *
     * @param runId the run that {@link #generate(GenerateSkill)} started
     * @return a future containing the run
     */
    CompletableFuture<SkillRun> getRun(String runId);

    /**
     * Lists the workspace's Skills, each with a summary of its latest version, the most recently updated first.
     *
     * @return a future containing the Skills
     */
    CompletableFuture<List<SkillSummary>> list();

    /**
     * Reads a Skill, with the {@code SKILL.md} of its served version, its versions, and the steps of its served
     * version.
     *
     * @param skillId the Skill
     * @return a future containing the Skill
     */
    CompletableFuture<SkillDetail> get(String skillId);

    /**
     * Approves or rejects the latest version of a Skill. Delegates to
     * {@link #review(String, SkillReviewDecision, String)} with no feedback.
     *
     * @param skillId the Skill
     * @param decision the decision
     * @return a future containing the review status
     */
    default CompletableFuture<ReviewSkillResult> review(String skillId, SkillReviewDecision decision) {
        return review(skillId, decision, null);
    }

    /**
     * Approves or rejects the latest version of a Skill, which must be pending review: a second decision fails with
     * HTTP 409. An approved version can be published; a rejected Skill returns to draft.
     *
     * @param skillId the Skill
     * @param decision the decision
     * @param feedback the feedback kept with the version, or null
     * @return a future containing the review status
     * @throws NullPointerException if {@code decision} is null
     */
    CompletableFuture<ReviewSkillResult> review(String skillId, SkillReviewDecision decision, String feedback);

    /**
     * Publishes the latest version of a Skill, which must be approved, as must every Skill that it calls (HTTP 409
     * otherwise). The service signs it when it has an attestation key.
     *
     * @param skillId the Skill
     * @return a future containing whether the version was signed
     */
    CompletableFuture<PublishSkillResult> publish(String skillId);

    /**
     * Deletes a Skill with all its versions; the memory it came from stays. The service refuses with HTTP 409 while
     * another Skill calls it or a run for it is in flight.
     *
     * @param skillId the Skill
     * @return a future containing the deleted Skill
     */
    CompletableFuture<DeleteSkillResult> delete(String skillId);

    /**
     * Lists the workspace's published Skills as an agentskills.io discovery manifest: each with its served version,
     * digest, whether it is attested, and its download path.
     *
     * @return a future containing the manifest
     */
    CompletableFuture<PublishedSkills> listPublished();

    /**
     * Downloads the package of a Skill's served version: the published one, else the latest. Delegates to
     * {@link #download(String, String)}.
     *
     * @param skillId the Skill
     * @return a future containing the zip's bytes
     */
    default CompletableFuture<byte[]> download(String skillId) {
        return download(skillId, null);
    }

    /**
     * Downloads a Skill's package: a zip of {@code SKILL.md}, {@code references/*.md} and {@code provenance.json},
     * and {@code attestation.jws} when the version was signed.
     *
     * @param skillId the Skill
     * @param versionId the version, or null for the served version
     * @return a future containing the zip's bytes, in a new array
     */
    CompletableFuture<byte[]> download(String skillId, String versionId);

    /**
     * Verifies the attestation of a Skill's served version. Delegates to {@link #verify(String, String)}.
     *
     * @param skillId the Skill
     * @return a future containing the check
     */
    default CompletableFuture<SkillVerification> verify(String skillId) {
        return verify(skillId, null);
    }

    /**
     * Verifies that a version's attestation holds and binds its current digest, and gives the reason when it does
     * not.
     *
     * @param skillId the Skill
     * @param versionId the version, or null for the served version
     * @return a future containing the check
     */
    CompletableFuture<SkillVerification> verify(String skillId, String versionId);

    /**
     * Explains the provenance of a Skill's served version. Delegates to {@link #explainProvenance(String, String)}.
     *
     * @param skillId the Skill
     * @return a future containing the provenance
     */
    default CompletableFuture<SkillProvenance> explainProvenance(String skillId) {
        return explainProvenance(skillId, null);
    }

    /**
     * Lists each claim and step of a version with the decisions, Entities, and Messages that ground it.
     *
     * @param skillId the Skill
     * @param versionId the version, or null for the served version
     * @return a future containing the provenance
     */
    CompletableFuture<SkillProvenance> explainProvenance(String skillId, String versionId);

    /**
     * Checks the drift of a Skill's served version. Delegates to {@link #getDrift(String, String)}.
     *
     * @param skillId the Skill
     * @return a future containing the drift report
     */
    default CompletableFuture<SkillDriftReport> getDrift(String skillId) {
        return getDrift(skillId, null);
    }

    /**
     * Checks a version's provenance against the memory now: the claims and steps whose sources were deleted or
     * merged, a sign to distill it again.
     *
     * @param skillId the Skill
     * @param versionId the version, or null for the served version
     * @return a future containing the drift report
     */
    CompletableFuture<SkillDriftReport> getDrift(String skillId, String versionId);

    /**
     * Audits the workspace's Skills: ungrounded steps, published Skills with no validation, Skills that share
     * sources or nearly all of them, and the drifted ones.
     *
     * @return a future containing the audit
     */
    CompletableFuture<SkillGovernance> getGovernance();

    /**
     * Checks an edit of the served version's procedure. Delegates to {@link #previewEdit(String, List, String)}.
     *
     * @param skillId the Skill
     * @param ops the changes, in order
     * @return a future containing the steps with the edit applied
     */
    default CompletableFuture<SkillEditPreview> previewEdit(String skillId, List<SkillEditOp> ops) {
        return previewEdit(skillId, ops, null);
    }

    /**
     * Checks an edit of a version's procedure against its graph, and returns the steps with the edit applied,
     * without changing the Skill.
     *
     * @param skillId the Skill
     * @param ops the changes, in order
     * @param versionId the version, or null for the served version
     * @return a future containing the steps with the edit applied, and whether they are valid
     * @throws NullPointerException if {@code ops} is null
     */
    CompletableFuture<SkillEditPreview> previewEdit(String skillId, List<SkillEditOp> ops, String versionId);

    /**
     * Commits an edit of the served version's procedure. Delegates to {@link #commitEdit(String, List, String)}.
     *
     * @param skillId the Skill
     * @param ops the changes, in order
     * @return a future containing the queued run
     */
    default CompletableFuture<SkillRunStarted> commitEdit(String skillId, List<SkillEditOp> ops) {
        return commitEdit(skillId, ops, null);
    }

    /**
     * Checks an edit again and queues a run that applies it as a new version for review; the published version
     * serves until that one is published. The service refuses an empty or invalid edit with HTTP 400.
     *
     * @param skillId the Skill
     * @param ops the changes, in order
     * @param versionId the version, or null for the served version
     * @return a future containing the queued run
     * @throws NullPointerException if {@code ops} is null
     */
    CompletableFuture<SkillRunStarted> commitEdit(String skillId, List<SkillEditOp> ops, String versionId);

    /**
     * Extracts steps into a sub-procedure Skill that the service names. Delegates to
     * {@link #extractSubprocedure(String, List, String)}.
     *
     * @param skillId the Skill
     * @param stepIds the steps to lift out
     * @return a future containing the queued run
     */
    default CompletableFuture<ExtractSubprocedureResult> extractSubprocedure(String skillId, List<String> stepIds) {
        return extractSubprocedure(skillId, stepIds, null);
    }

    /**
     * Queues a run that lifts steps of the served version, none of them a call step, into a new sub-procedure Skill,
     * which the parent then calls. The service answers HTTP 501 when composition is off.
     *
     * @param skillId the Skill
     * @param stepIds the steps to lift out
     * @param name a name for the new Skill, or null
     * @return a future containing the queued run
     * @throws NullPointerException if {@code stepIds} is null
     */
    CompletableFuture<ExtractSubprocedureResult> extractSubprocedure(String skillId, List<String> stepIds, String name);
}
