package com.neo4jlabs.nams.http;

import com.neo4jlabs.nams.MemoryClient;
import com.neo4jlabs.nams.MemoryClientConfiguration;
import com.neo4jlabs.nams.http.internal.HttpTransports;
import java.net.http.HttpClient;

public enum JsonCodecUnderTest {
    JACKSON_3,
    JACKSON_2;

    /** A client on the default JDK transport that uses this codec instead of automatic selection. */
    public MemoryClient client(MemoryClientConfiguration configuration) {
        return new HttpMemoryClient(
                configuration.baseUrl(),
                configuration.apiKey(),
                HttpTransports.select(HttpClient.newHttpClient()),
                codec(),
                new ClientLogging());
    }

    JsonCodec codec() {
        return switch (this) {
            case JACKSON_3 -> new Jackson3JsonCodec();
            case JACKSON_2 -> new Jackson2JsonCodec();
        };
    }
}
