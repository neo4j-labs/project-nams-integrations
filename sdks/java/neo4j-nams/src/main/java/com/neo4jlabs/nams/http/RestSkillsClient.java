package com.neo4jlabs.nams.http;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.neo4jlabs.nams.skill.DeleteSkillResult;
import com.neo4jlabs.nams.skill.ExtractSubprocedureResult;
import com.neo4jlabs.nams.skill.GenerateSkill;
import com.neo4jlabs.nams.skill.GenerateSkillResult;
import com.neo4jlabs.nams.skill.PublishSkillResult;
import com.neo4jlabs.nams.skill.PublishedSkill;
import com.neo4jlabs.nams.skill.PublishedSkills;
import com.neo4jlabs.nams.skill.ReviewSkillResult;
import com.neo4jlabs.nams.skill.SkillCapabilities;
import com.neo4jlabs.nams.skill.SkillDetail;
import com.neo4jlabs.nams.skill.SkillDriftReport;
import com.neo4jlabs.nams.skill.SkillEditOp;
import com.neo4jlabs.nams.skill.SkillEditPreview;
import com.neo4jlabs.nams.skill.SkillGovernance;
import com.neo4jlabs.nams.skill.SkillProcedureFormat;
import com.neo4jlabs.nams.skill.SkillProvenance;
import com.neo4jlabs.nams.skill.SkillReviewDecision;
import com.neo4jlabs.nams.skill.SkillRun;
import com.neo4jlabs.nams.skill.SkillRunStarted;
import com.neo4jlabs.nams.skill.SkillScope;
import com.neo4jlabs.nams.skill.SkillSummary;
import com.neo4jlabs.nams.skill.SkillVerification;
import com.neo4jlabs.nams.skill.SkillsClient;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * The Skills namespace over the hosted REST API. The service names each field of an answer as the result records do,
 * but for the manifest's {@code $schema}.
 */
final class RestSkillsClient implements SkillsClient {
    private final RestCalls rest;

    RestSkillsClient(RestCalls rest) {
        this.rest = rest;
    }

    @Override
    public CompletableFuture<SkillCapabilities> getCapabilities() {
        return read("getSkillCapabilities", "/skills/capabilities", Map.of(), SkillCapabilities.class);
    }

    @Override
    public CompletableFuture<GenerateSkillResult> generate(GenerateSkill request) {
        Objects.requireNonNull(request, "request");
        var wire = new GenerateRequest(
                ScopeRequest.of(request.scope()),
                request.nameHint(),
                request.skillId(),
                request.getProcedureFormat()
                        .map(SkillProcedureFormat::wireValue)
                        .orElse(null));
        return rest.post(
                "generateSkill",
                "/skills/generate",
                Map.of(),
                wire,
                GenerateResponse.class,
                response -> new GenerateSkillResult(
                        response.runId(), response.status(), Boolean.TRUE.equals(response.deduplicated())));
    }

    @Override
    public CompletableFuture<SkillRun> getRun(String runId) {
        return read("getSkillRun", "/skills/runs/{runId}", Map.of("runId", runId), SkillRun.class);
    }

    @Override
    public CompletableFuture<List<SkillSummary>> list() {
        return rest.get(
                "listSkills",
                "/skills",
                Map.of(),
                SkillsResponse.class,
                response -> List.copyOf(RestCalls.nullToEmpty(response.skills())));
    }

    @Override
    public CompletableFuture<SkillDetail> get(String skillId) {
        return read("getSkill", "/skills/{skillId}", Map.of("skillId", skillId), SkillDetail.class);
    }

    @Override
    public CompletableFuture<ReviewSkillResult> review(String skillId, SkillReviewDecision decision, String feedback) {
        Objects.requireNonNull(decision, "decision");
        return rest.post(
                "reviewSkill",
                "/skills/{skillId}/review",
                Map.of("skillId", skillId),
                new ReviewRequest(decision.wireValue(), feedback),
                ReviewSkillResult.class,
                result -> result);
    }

    @Override
    public CompletableFuture<PublishSkillResult> publish(String skillId) {
        return rest.postWithoutBody(
                "publishSkill",
                "/skills/{skillId}/publish",
                Map.of("skillId", skillId),
                PublishSkillResult.class,
                result -> result);
    }

    @Override
    public CompletableFuture<DeleteSkillResult> delete(String skillId) {
        return rest.delete(
                "deleteSkill",
                "/skills/{skillId}",
                Map.of("skillId", skillId),
                DeleteSkillResult.class,
                result -> result);
    }

    @Override
    public CompletableFuture<PublishedSkills> listPublished() {
        return rest.get(
                "listPublishedSkills",
                "/skills/published",
                Map.of(),
                PublishedSkillsResponse.class,
                response -> new PublishedSkills(response.schema(), response.workspaceId(), response.skills()));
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
    public CompletableFuture<SkillVerification> verify(String skillId, String versionId) {
        return read(
                "verifySkill",
                versioned("/skills/{skillId}/verify", versionId),
                variables(skillId, versionId),
                SkillVerification.class);
    }

    @Override
    public CompletableFuture<SkillProvenance> explainProvenance(String skillId, String versionId) {
        return read(
                "explainSkillProvenance",
                versioned("/skills/{skillId}/explain-provenance", versionId),
                variables(skillId, versionId),
                SkillProvenance.class);
    }

    @Override
    public CompletableFuture<SkillDriftReport> getDrift(String skillId, String versionId) {
        return read(
                "getSkillDrift",
                versioned("/skills/{skillId}/drift", versionId),
                variables(skillId, versionId),
                SkillDriftReport.class);
    }

    @Override
    public CompletableFuture<SkillGovernance> getGovernance() {
        return read("getSkillGovernance", "/skills/governance", Map.of(), SkillGovernance.class);
    }

    @Override
    public CompletableFuture<SkillEditPreview> previewEdit(String skillId, List<SkillEditOp> ops, String versionId) {
        var wire = EditRequest.of(ops, versionId);
        return rest.post(
                "previewSkillEdit",
                "/skills/{skillId}/edit",
                Map.of("skillId", skillId),
                wire,
                SkillEditPreview.class,
                result -> result);
    }

    @Override
    public CompletableFuture<SkillRunStarted> commitEdit(String skillId, List<SkillEditOp> ops, String versionId) {
        var wire = EditRequest.of(ops, versionId);
        return rest.post(
                "commitSkillEdit",
                "/skills/{skillId}/edit/commit",
                Map.of("skillId", skillId),
                wire,
                SkillRunStarted.class,
                result -> result);
    }

    @Override
    public CompletableFuture<ExtractSubprocedureResult> extractSubprocedure(
            String skillId, List<String> stepIds, String name) {
        var wire = new ExtractRequest(List.copyOf(Objects.requireNonNull(stepIds, "stepIds")), name);
        return rest.post(
                "extractSkillSubprocedure",
                "/skills/{skillId}/extract-subprocedure",
                Map.of("skillId", skillId),
                wire,
                ExtractSubprocedureResult.class,
                result -> result);
    }

    private <T> CompletableFuture<T> read(String operation, String path, Map<String, Object> variables, Class<T> type) {
        return rest.get(operation, path, variables, type, result -> result);
    }

    private static String versioned(String path, String versionId) {
        return versionId == null ? path : path + "?version={versionId}";
    }

    private static Map<String, Object> variables(String skillId, String versionId) {
        return versionId == null ? Map.of("skillId", skillId) : Map.of("skillId", skillId, "versionId", versionId);
    }

    private record GenerateRequest(ScopeRequest scope, String nameHint, String skillId, String procedureFormat) {}

    private record GenerateResponse(String runId, String status, Boolean deduplicated) {}

    private record ReviewRequest(String decision, String feedback) {}

    private record SkillsResponse(List<SkillSummary> skills) {}

    private record PublishedSkillsResponse(
            @JsonProperty("$schema") String schema, String workspaceId, List<PublishedSkill> skills) {}

    private record EditRequest(List<EditOp> ops, String version) {
        static EditRequest of(List<SkillEditOp> ops, String version) {
            Objects.requireNonNull(ops, "ops");
            return new EditRequest(ops.stream().map(EditOp::of).toList(), version);
        }
    }

    private record EditOp(String op, String stepId, Integer position, String kind, String criterion) {
        static EditOp of(SkillEditOp op) {
            return new EditOp(op.op().wireValue(), op.stepId(), op.position(), op.kind(), op.criterion());
        }
    }

    private record ExtractRequest(List<String> stepIds, String name) {}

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
