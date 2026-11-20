package com.neo4jlabs.nams.skill;

import java.util.List;

/**
 * A sub-scope to distill on its own: its identities are a scope for {@link SkillsClient#generate(GenerateSkill)}.
 *
 * @param label the concept that the sub-scope is about
 * @param conversationIds its Conversations
 * @param focusEntityIds its focus Entities
 */
public record SkillSplitSuggestion(String label, List<String> conversationIds, List<String> focusEntityIds) {
    public SkillSplitSuggestion {
        conversationIds = conversationIds == null ? List.of() : List.copyOf(conversationIds);
        focusEntityIds = focusEntityIds == null ? List.of() : List.copyOf(focusEntityIds);
    }
}
