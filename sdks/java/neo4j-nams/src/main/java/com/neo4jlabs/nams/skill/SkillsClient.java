package com.neo4jlabs.nams.skill;

import com.neo4jlabs.nams.MemoryClient;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * The Skills that the service distills from a workspace's memory. Obtained from {@link MemoryClient#skills()}. The
 * operations are hosted-only: on the bridge transport they fail with
 * {@link com.neo4jlabs.nams.exception.NotSupportedException} before any request.
 *
 * <p>The pinned spec declares no fields for these responses, so each operation but {@link #download(String)} returns
 * the JSON object that the service sends: an immutable map in the service's order, whose values are strings, numbers,
 * booleans, nulls, and immutable lists and maps.
 */
public interface SkillsClient {
    /**
     * Reads which Skill features the service enables ({@code distillation}, {@code composition},
     * {@code autosuggest}, {@code attestationConfigured}) and its publish thresholds ({@code groundingThreshold},
     * {@code coverageThreshold}). A call to a feature that is off fails with HTTP 501.
     *
     * @return a future containing the service's answer
     */
    CompletableFuture<Map<String, Object>> getCapabilities();

    /**
     * Starts distilling a new Skill from a scope. Delegates to {@link #generate(GenerateSkill)}.
     *
     * @param scope the memory to distill
     * @return a future containing the service's answer, with the {@code runId} to read with {@link #getRun(String)}
     * @throws NullPointerException if {@code scope} is null
     */
    default CompletableFuture<Map<String, Object>> generate(SkillScope scope) {
        return generate(new GenerateSkill(scope));
    }

    /**
     * Starts distilling a Skill. The service answers at once with the {@code runId} to read with
     * {@link #getRun(String)}; the same scope and Skill sent again within two minutes, while that run is in flight,
     * return that run with {@code deduplicated}.
     *
     * @param request the scope, and the optional name hint, Skill, and procedure format
     * @return a future containing the service's answer
     * @throws NullPointerException if {@code request} is null
     */
    CompletableFuture<Map<String, Object>> generate(GenerateSkill request);

    /**
     * Reads a distillation run: its {@code status} ({@code queued}, then the stage it is in, then
     * {@code succeeded} or {@code failed}), its {@code progress}, and once it succeeds its scores and the
     * {@code skillId} and {@code skillVersionId} it made.
     *
     * @param runId the run that {@link #generate(GenerateSkill)} started
     * @return a future containing the service's answer
     */
    CompletableFuture<Map<String, Object>> getRun(String runId);

    /**
     * Lists the workspace's Skills under {@code skills}, each with a summary of its latest version.
     *
     * @return a future containing the service's answer
     */
    CompletableFuture<Map<String, Object>> list();

    /**
     * Reads a Skill under {@code skill}, with the {@code SKILL.md} of its served version, its {@code versions}, and
     * the {@code steps} of its served version.
     *
     * @param skillId the Skill
     * @return a future containing the service's answer
     */
    CompletableFuture<Map<String, Object>> get(String skillId);

    /**
     * Approves or rejects the latest version of a Skill. Delegates to
     * {@link #review(String, SkillReviewDecision, String)} with no feedback.
     *
     * @param skillId the Skill
     * @param decision the decision
     * @return a future containing the service's answer
     */
    default CompletableFuture<Map<String, Object>> review(String skillId, SkillReviewDecision decision) {
        return review(skillId, decision, null);
    }

    /**
     * Approves or rejects the latest version of a Skill, which must be pending review: a second decision fails with
     * HTTP 409. An approved version can be published; a rejected Skill returns to draft.
     *
     * @param skillId the Skill
     * @param decision the decision
     * @param feedback the feedback kept with the version, or null
     * @return a future containing the service's answer
     * @throws NullPointerException if {@code decision} is null
     */
    CompletableFuture<Map<String, Object>> review(String skillId, SkillReviewDecision decision, String feedback);

    /**
     * Publishes the latest version of a Skill, which must be approved, as must every Skill that it calls (HTTP 409
     * otherwise). The service signs it when it has an attestation key.
     *
     * @param skillId the Skill
     * @return a future containing the service's answer
     */
    CompletableFuture<Map<String, Object>> publish(String skillId);

    /**
     * Deletes a Skill with all its versions; the memory it came from stays. The service refuses with HTTP 409 while
     * another Skill calls it or a run for it is in flight.
     *
     * @param skillId the Skill
     * @return a future containing the service's answer
     */
    CompletableFuture<Map<String, Object>> delete(String skillId);

    /**
     * Lists the workspace's published Skills under {@code skills}, as an agentskills.io discovery list: each with its
     * served version, digest, whether it is attested, and its download path.
     *
     * @return a future containing the service's answer
     */
    CompletableFuture<Map<String, Object>> listPublished();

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
     * @return a future containing the service's answer
     */
    default CompletableFuture<Map<String, Object>> verify(String skillId) {
        return verify(skillId, null);
    }

    /**
     * Verifies that a version's attestation holds and binds its current digest: {@code verified}, and a
     * {@code reason} when it does not.
     *
     * @param skillId the Skill
     * @param versionId the version, or null for the served version
     * @return a future containing the service's answer
     */
    CompletableFuture<Map<String, Object>> verify(String skillId, String versionId);

    /**
     * Explains the provenance of a Skill's served version. Delegates to {@link #explainProvenance(String, String)}.
     *
     * @param skillId the Skill
     * @return a future containing the service's answer
     */
    default CompletableFuture<Map<String, Object>> explainProvenance(String skillId) {
        return explainProvenance(skillId, null);
    }

    /**
     * Lists each claim and step of a version with the decisions, Entities, and Messages that ground it.
     *
     * @param skillId the Skill
     * @param versionId the version, or null for the served version
     * @return a future containing the service's answer
     */
    CompletableFuture<Map<String, Object>> explainProvenance(String skillId, String versionId);

    /**
     * Checks the drift of a Skill's served version. Delegates to {@link #getDrift(String, String)}.
     *
     * @param skillId the Skill
     * @return a future containing the service's answer
     */
    default CompletableFuture<Map<String, Object>> getDrift(String skillId) {
        return getDrift(skillId, null);
    }

    /**
     * Checks a version's provenance against the memory now: the claims and steps whose sources were deleted or
     * merged, a sign to distill it again.
     *
     * @param skillId the Skill
     * @param versionId the version, or null for the served version
     * @return a future containing the service's answer
     */
    CompletableFuture<Map<String, Object>> getDrift(String skillId, String versionId);

    /**
     * Audits the workspace's Skills: ungrounded steps, published Skills with no validation, Skills that share
     * sources ({@code reuseCandidates}) or nearly all of them ({@code duplicateSkills}), and the drifted ones.
     *
     * @return a future containing the service's answer
     */
    CompletableFuture<Map<String, Object>> getGovernance();
}
