package com.neo4jlabs.nams.e2e;

import java.util.ArrayList;
import java.util.Optional;
import java.util.function.Function;

/**
 * Decides whether the live suites run.
 *
 * <p>
 * The client falls back to the production URL when {@code MEMORY_ENDPOINT} is absent, so the live
 * suites skip instead, and the reason names each of {@code MEMORY_API_KEY} and
 * {@code MEMORY_ENDPOINT} that is missing. CI sets {@code MEMORY_ENDPOINT} to the NAMS dev API, and
 * {@code MEMORY_API_KEY} to the key of a workspace that only the job uses.
 */
public final class E2EEnvironment {
    private E2EEnvironment() {
    }

    public static Optional<String> skipReason(Function<String, String> getenv) {
        var missing = new ArrayList<String>();
        if (isBlank(getenv.apply("MEMORY_API_KEY"))) {
            missing.add("MEMORY_API_KEY");
        }
        if (isBlank(getenv.apply("MEMORY_ENDPOINT"))) {
            missing.add("MEMORY_ENDPOINT");
        }
        if (missing.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(String.join(" and ", missing) + (missing.size() > 1 ? " are" : " is") + " not set");
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
