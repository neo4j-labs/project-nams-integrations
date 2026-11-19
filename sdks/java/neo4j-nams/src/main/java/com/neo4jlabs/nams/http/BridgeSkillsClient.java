package com.neo4jlabs.nams.http;

import com.neo4jlabs.nams.exception.NotSupportedException;
import com.neo4jlabs.nams.skill.GenerateSkill;
import com.neo4jlabs.nams.skill.SkillReviewDecision;
import com.neo4jlabs.nams.skill.SkillsClient;
import java.util.Map;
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
    public CompletableFuture<Map<String, Object>> getCapabilities() {
        return bridge.notSupported("getSkillCapabilities");
    }

    @Override
    public CompletableFuture<Map<String, Object>> generate(GenerateSkill request) {
        Objects.requireNonNull(request, "request");
        return bridge.notSupported("generateSkill");
    }

    @Override
    public CompletableFuture<Map<String, Object>> getRun(String runId) {
        return bridge.notSupported("getSkillRun");
    }

    @Override
    public CompletableFuture<Map<String, Object>> list() {
        return bridge.notSupported("listSkills");
    }

    @Override
    public CompletableFuture<Map<String, Object>> get(String skillId) {
        return bridge.notSupported("getSkill");
    }

    @Override
    public CompletableFuture<Map<String, Object>> review(
            String skillId, SkillReviewDecision decision, String feedback) {
        Objects.requireNonNull(decision, "decision");
        return bridge.notSupported("reviewSkill");
    }

    @Override
    public CompletableFuture<Map<String, Object>> publish(String skillId) {
        return bridge.notSupported("publishSkill");
    }

    @Override
    public CompletableFuture<Map<String, Object>> delete(String skillId) {
        return bridge.notSupported("deleteSkill");
    }

    @Override
    public CompletableFuture<Map<String, Object>> listPublished() {
        return bridge.notSupported("listPublishedSkills");
    }

    @Override
    public CompletableFuture<byte[]> download(String skillId, String versionId) {
        return bridge.notSupported("downloadSkill");
    }

    @Override
    public CompletableFuture<Map<String, Object>> verify(String skillId, String versionId) {
        return bridge.notSupported("verifySkill");
    }

    @Override
    public CompletableFuture<Map<String, Object>> explainProvenance(String skillId, String versionId) {
        return bridge.notSupported("explainSkillProvenance");
    }

    @Override
    public CompletableFuture<Map<String, Object>> getDrift(String skillId, String versionId) {
        return bridge.notSupported("getSkillDrift");
    }

    @Override
    public CompletableFuture<Map<String, Object>> getGovernance() {
        return bridge.notSupported("getSkillGovernance");
    }
}
