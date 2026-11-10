package com.example.memory;

import org.junit.jupiter.api.Test;
import com.neo4jlabs.nams.MemoryClient;
import com.neo4jlabs.nams.MemoryClientConfiguration;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class NamsClientDependencyTest {
    @Test void clientIsAvailable() {
        assertNotNull(MemoryClient.create(MemoryClientConfiguration.builder()
            .baseUrl("http://localhost:18080/v1")
            .apiKey("test-key")
            .build()));
    }
}
