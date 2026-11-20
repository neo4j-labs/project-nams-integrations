package com.neo4jlabs.nams.workspace;

/**
 * A workspace's Entity-resolution thresholds. A null component is one that the service did not send, or that
 * {@link WorkspaceClient#setResolutionConfig(ResolutionConfig)} leaves to the service's default, not to its stored
 * value.
 *
 * @param enabled whether the service resolves new Entities against existing ones, or null
 * @param autoMergeThreshold the score at or above which a new Entity merges into a match, or null
 * @param reviewThreshold the score at or above which a match goes to review, or null
 * @param embeddingWeight the weight of the embedding score, or null
 * @param fuzzyWeight the weight of the fuzzy name score, or null
 * @param fuzzyMinScore the lowest fuzzy name score that counts, or null
 * @param semanticMinScore the lowest embedding score that counts, or null
 * @param topK how many candidates the service scores, or null
 * @param typeStrict whether a match must have the same type, or null
 * @param corefMerge whether an Entity merges into the one that a coreference resolves it to, or null
 * @param vectorOverfetch how many more vector candidates than {@code topK} the service reads before it scores them, or
 *     null
 */
public record ResolutionConfig(
        Boolean enabled,
        Double autoMergeThreshold,
        Double reviewThreshold,
        Double embeddingWeight,
        Double fuzzyWeight,
        Double fuzzyMinScore,
        Double semanticMinScore,
        Integer topK,
        Boolean typeStrict,
        Boolean corefMerge,
        Integer vectorOverfetch) {
    /**
     * Returns a config with every component null, which sets the service's defaults.
     *
     * @return the config
     */
    public static ResolutionConfig defaults() {
        return new ResolutionConfig(null, null, null, null, null, null, null, null, null, null, null);
    }

    /**
     * Returns a copy with enabled set.
     *
     * @param value whether the service resolves new Entities against existing ones
     * @return the copy
     */
    public ResolutionConfig withEnabled(boolean value) {
        return new ResolutionConfig(
                value,
                autoMergeThreshold,
                reviewThreshold,
                embeddingWeight,
                fuzzyWeight,
                fuzzyMinScore,
                semanticMinScore,
                topK,
                typeStrict,
                corefMerge,
                vectorOverfetch);
    }

    /**
     * Returns a copy with autoMergeThreshold set.
     *
     * @param value the score at or above which a new Entity merges into a match
     * @return the copy
     */
    public ResolutionConfig withAutoMergeThreshold(double value) {
        return new ResolutionConfig(
                enabled,
                value,
                reviewThreshold,
                embeddingWeight,
                fuzzyWeight,
                fuzzyMinScore,
                semanticMinScore,
                topK,
                typeStrict,
                corefMerge,
                vectorOverfetch);
    }

    /**
     * Returns a copy with reviewThreshold set.
     *
     * @param value the score at or above which a match goes to review
     * @return the copy
     */
    public ResolutionConfig withReviewThreshold(double value) {
        return new ResolutionConfig(
                enabled,
                autoMergeThreshold,
                value,
                embeddingWeight,
                fuzzyWeight,
                fuzzyMinScore,
                semanticMinScore,
                topK,
                typeStrict,
                corefMerge,
                vectorOverfetch);
    }

    /**
     * Returns a copy with embeddingWeight set.
     *
     * @param value the weight of the embedding score
     * @return the copy
     */
    public ResolutionConfig withEmbeddingWeight(double value) {
        return new ResolutionConfig(
                enabled,
                autoMergeThreshold,
                reviewThreshold,
                value,
                fuzzyWeight,
                fuzzyMinScore,
                semanticMinScore,
                topK,
                typeStrict,
                corefMerge,
                vectorOverfetch);
    }

    /**
     * Returns a copy with fuzzyWeight set.
     *
     * @param value the weight of the fuzzy name score
     * @return the copy
     */
    public ResolutionConfig withFuzzyWeight(double value) {
        return new ResolutionConfig(
                enabled,
                autoMergeThreshold,
                reviewThreshold,
                embeddingWeight,
                value,
                fuzzyMinScore,
                semanticMinScore,
                topK,
                typeStrict,
                corefMerge,
                vectorOverfetch);
    }

    /**
     * Returns a copy with fuzzyMinScore set.
     *
     * @param value the lowest fuzzy name score that counts
     * @return the copy
     */
    public ResolutionConfig withFuzzyMinScore(double value) {
        return new ResolutionConfig(
                enabled,
                autoMergeThreshold,
                reviewThreshold,
                embeddingWeight,
                fuzzyWeight,
                value,
                semanticMinScore,
                topK,
                typeStrict,
                corefMerge,
                vectorOverfetch);
    }

    /**
     * Returns a copy with semanticMinScore set.
     *
     * @param value the lowest embedding score that counts
     * @return the copy
     */
    public ResolutionConfig withSemanticMinScore(double value) {
        return new ResolutionConfig(
                enabled,
                autoMergeThreshold,
                reviewThreshold,
                embeddingWeight,
                fuzzyWeight,
                fuzzyMinScore,
                value,
                topK,
                typeStrict,
                corefMerge,
                vectorOverfetch);
    }

    /**
     * Returns a copy with topK set.
     *
     * @param value how many candidates the service scores
     * @return the copy
     */
    public ResolutionConfig withTopK(int value) {
        return new ResolutionConfig(
                enabled,
                autoMergeThreshold,
                reviewThreshold,
                embeddingWeight,
                fuzzyWeight,
                fuzzyMinScore,
                semanticMinScore,
                value,
                typeStrict,
                corefMerge,
                vectorOverfetch);
    }

    /**
     * Returns a copy with typeStrict set.
     *
     * @param value whether a match must have the same type
     * @return the copy
     */
    public ResolutionConfig withTypeStrict(boolean value) {
        return new ResolutionConfig(
                enabled,
                autoMergeThreshold,
                reviewThreshold,
                embeddingWeight,
                fuzzyWeight,
                fuzzyMinScore,
                semanticMinScore,
                topK,
                value,
                corefMerge,
                vectorOverfetch);
    }

    /**
     * Returns a copy with corefMerge set.
     *
     * @param value whether an Entity merges into the one that a coreference resolves it to
     * @return the copy
     */
    public ResolutionConfig withCorefMerge(boolean value) {
        return new ResolutionConfig(
                enabled,
                autoMergeThreshold,
                reviewThreshold,
                embeddingWeight,
                fuzzyWeight,
                fuzzyMinScore,
                semanticMinScore,
                topK,
                typeStrict,
                value,
                vectorOverfetch);
    }

    /**
     * Returns a copy with vectorOverfetch set.
     *
     * @param value how many more vector candidates than {@code topK} the service reads before it scores them
     * @return the copy
     */
    public ResolutionConfig withVectorOverfetch(int value) {
        return new ResolutionConfig(
                enabled,
                autoMergeThreshold,
                reviewThreshold,
                embeddingWeight,
                fuzzyWeight,
                fuzzyMinScore,
                semanticMinScore,
                topK,
                typeStrict,
                corefMerge,
                value);
    }
}
