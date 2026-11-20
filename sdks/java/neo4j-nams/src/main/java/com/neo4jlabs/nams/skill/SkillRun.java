package com.neo4jlabs.nams.skill;

import java.util.List;

/**
 * A distillation, scan, edit or extraction run.
 *
 * @param id the run
 * @param status {@code queued}, {@code snapshot_pinned}, {@code extracting}, {@code synthesizing}, {@code validating}
 *     or {@code packaging} while the run works; then {@code succeeded} or {@code failed}, or {@code done} for a scan
 * @param progress the percent done, from 0 to 100
 * @param error why the run failed, empty when it succeeded, or null
 * @param skillId its Skill, empty for a new Skill until the run succeeds, or null for a scan
 * @param skillVersionId the version that the run made, or null until it succeeds
 * @param groundingScore the grounding score, or null
 * @param coverageScore the coverage score, or null
 * @param failCode the quality gate that failed the run, such as {@code multi_procedure}, or empty
 * @param suggestSplit the candidates of a scan, or the procedures that a {@code multi_procedure} run found; empty when
 *     the run recorded none
 * @param suggestSplitJson the raw suggestions, or null
 * @param scopeJson the run's scope as JSON text, or null for an edit, extraction or repair run
 * @param createdAt when the run started
 * @param completedAt when the run succeeded or the scan ended, or null
 * @param kind {@code distill} or {@code scan}
 * @param batchId the create-all batch of the run, or null
 */
public record SkillRun(
        String id,
        String status,
        int progress,
        String error,
        String skillId,
        String skillVersionId,
        Double groundingScore,
        Double coverageScore,
        String failCode,
        List<SkillSplitSuggestion> suggestSplit,
        String suggestSplitJson,
        String scopeJson,
        String createdAt,
        String completedAt,
        String kind,
        String batchId) {
    public SkillRun {
        suggestSplit = suggestSplit == null ? List.of() : List.copyOf(suggestSplit);
    }
}
