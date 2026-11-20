package com.neo4jlabs.nams.skill;

import java.util.Objects;

/**
 * One change of an edit to a Skill's procedure; an edit applies its changes in order. Build one with the factory of
 * its kind, which sets the value that the kind needs.
 *
 * @param op the change
 * @param stepId the step that it changes
 * @param position the step's new position, for {@link SkillEditOpKind#REORDER}, or null
 * @param kind the step's new kind, {@code script} or {@code description}, for {@link SkillEditOpKind#RETYPE}, or null
 * @param criterion the step's new completion criterion, for {@link SkillEditOpKind#EDIT_CRITERION}, or null
 */
public record SkillEditOp(SkillEditOpKind op, String stepId, Integer position, String kind, String criterion) {
    public SkillEditOp {
        Objects.requireNonNull(op, "op");
        Objects.requireNonNull(stepId, "stepId");
    }

    /**
     * Moves a step to a new position.
     *
     * @param stepId the step
     * @param position its new position
     * @return the change
     */
    public static SkillEditOp reorder(String stepId, int position) {
        return new SkillEditOp(SkillEditOpKind.REORDER, stepId, position, null, null);
    }

    /**
     * Gives a step a new kind.
     *
     * @param stepId the step
     * @param kind {@code script} or {@code description}
     * @return the change
     */
    public static SkillEditOp retype(String stepId, String kind) {
        return new SkillEditOp(SkillEditOpKind.RETYPE, stepId, null, kind, null);
    }

    /**
     * Gives a step a new completion criterion.
     *
     * @param stepId the step
     * @param criterion its new completion criterion
     * @return the change
     */
    public static SkillEditOp editCriterion(String stepId, String criterion) {
        return new SkillEditOp(SkillEditOpKind.EDIT_CRITERION, stepId, null, null, criterion);
    }

    /**
     * Removes a step.
     *
     * @param stepId the step
     * @return the change
     */
    public static SkillEditOp remove(String stepId) {
        return new SkillEditOp(SkillEditOpKind.REMOVE, stepId, null, null, null);
    }
}
