package com.neo4jlabs.nams.http.integrations;

import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.neo4jlabs.nams.MemoryClientConfiguration;
import com.neo4jlabs.nams.e2e.E2EEnvironment;
import com.neo4jlabs.nams.http.JsonCodecUnderTest;
import com.neo4jlabs.nams.testsupport.OpenApiContract;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.opentest4j.TestAbortedException;

/**
 * Reruns every {@link MemoryClientContractTest} operation against the contract the configured
 * service publishes today, so an upstream change fails here only when it breaks this client.
 *
 * <p>
 * Maven Failsafe discovers it during {@code verify}. Every operation is skipped when the published
 * contract cannot be fetched, and fails when the fetched document is not a contract.
 * Skips are taken per operation because a class-level abort is not reported as skipped.
 */
class LiveContractIT extends MemoryClientContractTest {
    private static String skipReason;

    LiveContractIT(HttpClientUnderTest httpClient, JsonCodecUnderTest codec) {
        super(httpClient, codec);
    }

    @BeforeAll
    static void usePublishedContract() throws InterruptedException {
        var unset = E2EEnvironment.skipReason(System::getenv);
        if (unset.isPresent()) {
            skipReason = unset.get();
            return;
        }
        var service = MemoryClientConfiguration.builder().build().baseUrl();
        try {
            OpenApiContract.use(OpenApiContract.published(service.resolve("/openapi.json")));
        } catch (TestAbortedException unavailable) {
            skipReason = unavailable.getMessage();
        }
    }

    @BeforeEach
    void requirePublishedContract() {
        assumeTrue(skipReason == null, skipReason);
    }
}
