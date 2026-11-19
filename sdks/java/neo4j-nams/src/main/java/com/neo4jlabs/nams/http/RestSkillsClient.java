package com.neo4jlabs.nams.http;

import com.neo4jlabs.nams.skill.GenerateSkill;
import com.neo4jlabs.nams.skill.SkillProcedureFormat;
import com.neo4jlabs.nams.skill.SkillReviewDecision;
import com.neo4jlabs.nams.skill.SkillScope;
import com.neo4jlabs.nams.skill.SkillsClient;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * The Skills namespace over the hosted REST API. The pinned spec declares no response fields, so each answer is the
 * JSON object that the service sends.
 */
final class RestSkillsClient implements SkillsClient {
    private final RestCalls rest;

    RestSkillsClient(RestCalls rest) {
        this.rest = rest;
    }

    @Override
    public CompletableFuture<Map<String, Object>> getCapabilities() {
        return read("getSkillCapabilities", "/skills/capabilities", Map.of());
    }

    @Override
    public CompletableFuture<Map<String, Object>> generate(GenerateSkill request) {
        Objects.requireNonNull(request, "request");
        var wire = new GenerateRequest(
                ScopeRequest.of(request.scope()),
                request.nameHint(),
                request.skillId(),
                request.getProcedureFormat()
                        .map(SkillProcedureFormat::wireValue)
                        .orElse(null));
        return rest.post("generateSkill", "/skills/generate", Map.of(), wire, Object.class, JsonValues::object);
    }

    @Override
    public CompletableFuture<Map<String, Object>> getRun(String runId) {
        return read("getSkillRun", "/skills/runs/{runId}", Map.of("runId", runId));
    }

    @Override
    public CompletableFuture<Map<String, Object>> list() {
        return read("listSkills", "/skills", Map.of());
    }

    @Override
    public CompletableFuture<Map<String, Object>> get(String skillId) {
        return read("getSkill", "/skills/{skillId}", Map.of("skillId", skillId));
    }

    @Override
    public CompletableFuture<Map<String, Object>> review(
            String skillId, SkillReviewDecision decision, String feedback) {
        Objects.requireNonNull(decision, "decision");
        return rest.post(
                "reviewSkill",
                "/skills/{skillId}/review",
                Map.of("skillId", skillId),
                new ReviewRequest(decision.wireValue(), feedback),
                Object.class,
                JsonValues::object);
    }

    @Override
    public CompletableFuture<Map<String, Object>> publish(String skillId) {
        return rest.postWithoutBody(
                "publishSkill",
                "/skills/{skillId}/publish",
                Map.of("skillId", skillId),
                Object.class,
                JsonValues::object);
    }

    @Override
    public CompletableFuture<Map<String, Object>> delete(String skillId) {
        return rest.delete(
                "deleteSkill", "/skills/{skillId}", Map.of("skillId", skillId), Object.class, JsonValues::object);
    }

    @Override
    public CompletableFuture<Map<String, Object>> listPublished() {
        return read("listPublishedSkills", "/skills/published", Map.of());
    }

    @Override
    public CompletableFuture<byte[]> download(String skillId, String versionId) {
        return rest.getBytes(
                "downloadSkill",
                versioned("/skills/{skillId}/download", versionId),
                variables(skillId, versionId),
                "application/zip");
    }

    @Override
    public CompletableFuture<Map<String, Object>> verify(String skillId, String versionId) {
        return read("verifySkill", versioned("/skills/{skillId}/verify", versionId), variables(skillId, versionId));
    }

    @Override
    public CompletableFuture<Map<String, Object>> explainProvenance(String skillId, String versionId) {
        return read(
                "explainSkillProvenance",
                versioned("/skills/{skillId}/explain-provenance", versionId),
                variables(skillId, versionId));
    }

    @Override
    public CompletableFuture<Map<String, Object>> getDrift(String skillId, String versionId) {
        return read("getSkillDrift", versioned("/skills/{skillId}/drift", versionId), variables(skillId, versionId));
    }

    @Override
    public CompletableFuture<Map<String, Object>> getGovernance() {
        return read("getSkillGovernance", "/skills/governance", Map.of());
    }

    private CompletableFuture<Map<String, Object>> read(String operation, String path, Map<String, Object> variables) {
        return rest.get(operation, path, variables, Object.class, JsonValues::object);
    }

    private static String versioned(String path, String versionId) {
        return versionId == null ? path : path + "?version={versionId}";
    }

    private static Map<String, Object> variables(String skillId, String versionId) {
        return versionId == null ? Map.of("skillId", skillId) : Map.of("skillId", skillId, "versionId", versionId);
    }

    private record GenerateRequest(ScopeRequest scope, String nameHint, String skillId, String procedureFormat) {}

    private record ReviewRequest(String decision, String feedback) {}

    /** The scope as the service names its fields; an empty list is left out. */
    private record ScopeRequest(
            String type,
            String userId,
            List<UUID> conversationIds,
            List<UUID> traceIds,
            UUID entityId,
            String ontologyClass,
            String from,
            String to,
            List<UUID> focusEntityIds) {
        static ScopeRequest of(SkillScope scope) {
            return new ScopeRequest(
                    scope.type().wireValue(),
                    scope.userId(),
                    emptyToNull(scope.conversationIds()),
                    emptyToNull(scope.traceIds()),
                    scope.entityId(),
                    scope.ontologyClass(),
                    text(scope.from()),
                    text(scope.to()),
                    emptyToNull(scope.focusEntityIds()));
        }

        private static List<UUID> emptyToNull(List<UUID> ids) {
            return ids.isEmpty() ? null : ids;
        }

        private static String text(Instant instant) {
            return instant == null ? null : instant.toString();
        }
    }
}
