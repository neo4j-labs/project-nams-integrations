package com.neo4jlabs.nams.http;

import com.neo4jlabs.nams.exception.NotSupportedException;
import com.neo4jlabs.nams.skill.DeleteSkillResult;
import com.neo4jlabs.nams.skill.ExtractSubprocedureResult;
import com.neo4jlabs.nams.skill.GenerateSkill;
import com.neo4jlabs.nams.skill.GenerateSkillResult;
import com.neo4jlabs.nams.skill.PublishSkillResult;
import com.neo4jlabs.nams.skill.PublishedSkills;
import com.neo4jlabs.nams.skill.ReviewSkillResult;
import com.neo4jlabs.nams.skill.SkillCapabilities;
import com.neo4jlabs.nams.skill.SkillDetail;
import com.neo4jlabs.nams.skill.SkillDriftReport;
import com.neo4jlabs.nams.skill.SkillEditOp;
import com.neo4jlabs.nams.skill.SkillEditPreview;
import com.neo4jlabs.nams.skill.SkillGovernance;
import com.neo4jlabs.nams.skill.SkillProvenance;
import com.neo4jlabs.nams.skill.SkillReviewDecision;
import com.neo4jlabs.nams.skill.SkillRun;
import com.neo4jlabs.nams.skill.SkillRunStarted;
import com.neo4jlabs.nams.skill.SkillSummary;
import com.neo4jlabs.nams.skill.SkillVerification;
import com.neo4jlabs.nams.skill.SkillsClient;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;

/**
 * The Skills namespace over the TCK bridge protocol, which has no Skills method: each operation fails with
 * {@link NotSupportedException} before any request.
 */
final class BridgeSkillsClient implements SkillsClient {
    private final BridgeCalls bridge;

    BridgeSkillsClient(BridgeCalls bridge) {
        this.bridge = bridge;
    }

    @Override
    public CompletableFuture<SkillCapabilities> getCapabilities() {
        return bridge.notSupported("getSkillCapabilities");
    }

    @Override
    public CompletableFuture<GenerateSkillResult> generate(GenerateSkill request) {
        Objects.requireNonNull(request, "request");
        return bridge.notSupported("generateSkill");
    }

    @Override
    public CompletableFuture<SkillRun> getRun(String runId) {
        return bridge.notSupported("getSkillRun");
    }

    @Override
    public CompletableFuture<List<SkillSummary>> list() {
        return bridge.notSupported("listSkills");
    }

    @Override
    public CompletableFuture<SkillDetail> get(String skillId) {
        return bridge.notSupported("getSkill");
    }

    @Override
    public CompletableFuture<ReviewSkillResult> review(String skillId, SkillReviewDecision decision, String feedback) {
        Objects.requireNonNull(decision, "decision");
        return bridge.notSupported("reviewSkill");
    }

    @Override
    public CompletableFuture<PublishSkillResult> publish(String skillId) {
        return bridge.notSupported("publishSkill");
    }

    @Override
    public CompletableFuture<DeleteSkillResult> delete(String skillId) {
        return bridge.notSupported("deleteSkill");
    }

    @Override
    public CompletableFuture<PublishedSkills> listPublished() {
        return bridge.notSupported("listPublishedSkills");
    }

    @Override
    public CompletableFuture<byte[]> download(String skillId, String versionId) {
        return bridge.notSupported("downloadSkill");
    }

    @Override
    public CompletableFuture<SkillVerification> verify(String skillId, String versionId) {
        return bridge.notSupported("verifySkill");
    }

    @Override
    public CompletableFuture<SkillProvenance> explainProvenance(String skillId, String versionId) {
        return bridge.notSupported("explainSkillProvenance");
    }

    @Override
    public CompletableFuture<SkillDriftReport> getDrift(String skillId, String versionId) {
        return bridge.notSupported("getSkillDrift");
    }

    @Override
    public CompletableFuture<SkillGovernance> getGovernance() {
        return bridge.notSupported("getSkillGovernance");
    }

    @Override
    public CompletableFuture<SkillEditPreview> previewEdit(String skillId, List<SkillEditOp> ops, String versionId) {
        Objects.requireNonNull(ops, "ops");
        return bridge.notSupported("previewSkillEdit");
    }

    @Override
    public CompletableFuture<SkillRunStarted> commitEdit(String skillId, List<SkillEditOp> ops, String versionId) {
        Objects.requireNonNull(ops, "ops");
        return bridge.notSupported("commitSkillEdit");
    }

    @Override
    public CompletableFuture<ExtractSubprocedureResult> extractSubprocedure(
            String skillId, List<String> stepIds, String name) {
        Objects.requireNonNull(stepIds, "stepIds");
        return bridge.notSupported("extractSkillSubprocedure");
    }
}
