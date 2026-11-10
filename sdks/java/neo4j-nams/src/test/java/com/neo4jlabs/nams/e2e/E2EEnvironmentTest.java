package com.neo4jlabs.nams.e2e;

import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;

class E2EEnvironmentTest {
    private static final String DEV = "https://nams.development.example.test/v1";

    private static Function<String, String> env(Map<String, String> values) {
        return values::get;
    }

    @Test
    void runsWhenEndpointAndKeyAreSet() {
        assertThat(E2EEnvironment.skipReason(env(Map.of("MEMORY_ENDPOINT", DEV, "MEMORY_API_KEY", "key"))))
                .isEmpty();
    }

    @Test
    void skipsWithoutAnEndpointInsteadOfUsingProduction() {
        assertThat(E2EEnvironment.skipReason(env(Map.of("MEMORY_API_KEY", "key"))))
                .contains("MEMORY_ENDPOINT is not set");
    }

    @Test
    void skipsWithABlankKey() {
        assertThat(E2EEnvironment.skipReason(env(Map.of("MEMORY_ENDPOINT", DEV, "MEMORY_API_KEY", " \t"))))
                .contains("MEMORY_API_KEY is not set");
    }

    @Test
    void namesBothVariablesWhenBothAreMissing() {
        assertThat(E2EEnvironment.skipReason(env(Map.of())))
                .contains("MEMORY_API_KEY and MEMORY_ENDPOINT are not set");
    }

    @Test
    void readsTheUserIdPrefix() {
        assertThat(E2EEnvironment.userIdPrefix(env(Map.of("MEMORY_E2E_USER_ID", " e2e-7-1-java "))))
                .isEqualTo("e2e-7-1-java");
    }

    @Test
    void defaultsTheUserIdPrefix() {
        assertThat(E2EEnvironment.userIdPrefix(env(Map.of()))).isEqualTo("tck-e2e-java");
    }
}
