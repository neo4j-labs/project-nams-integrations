package com.neo4jlabs.nams.conversation;

import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.stubFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.neo4jlabs.nams.testsupport.TestAwaitSupport.await;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import com.neo4jlabs.nams.MemoryClient;
import com.neo4jlabs.nams.MemoryClientConfiguration;
import com.neo4jlabs.nams.exception.ResponseDecodingException;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@WireMockTest
class ExtractionStatusReadTest {
    private static final UUID ID = UUID.fromString("a2f55d70-838f-4c41-ae7d-dad30fd25720");
    private static final String PATH = "/v1/conversations/" + ID + "/extraction-status";

    @ParameterizedTest
    @ValueSource(strings = {"{\"summary\":{}}", "{\"messages\":null,\"summary\":{}}"})
    void rejectsMissingOrNullMessages(String body, WireMockRuntimeInfo server) {
        stubFor(get(urlEqualTo(PATH)).willReturn(okJson(body)));

        assertThatThrownBy(() -> await(client(server).shortTerm().getExtractionStatus(ID)))
                .isInstanceOf(ResponseDecodingException.class);
    }

    @Test
    void aStateThisClientDoesNotKnowIsNull(WireMockRuntimeInfo server) {
        stubFor(get(urlEqualTo(PATH)).willReturn(okJson("""
                {"messages":[{"id":"00000000-0000-0000-0000-000000000001","role":"user","status":"queued",
                  "lastRunAt":null,"attempts":0,"error":null}],
                 "summary":{"queued":1}}
                """)));

        var status = await(client(server).shortTerm().getExtractionStatus(ID));

        assertThat(status.messages())
                .singleElement()
                .extracting(MessageExtractionStatus::status)
                .isNull();
        assertThat(status.summary()).isEqualTo(Map.of("queued", 1L));
    }

    private static MemoryClient client(WireMockRuntimeInfo server) {
        return MemoryClient.create(MemoryClientConfiguration.builder()
                .baseUrl(server.getHttpBaseUrl() + "/v1")
                .apiKey("key")
                .build());
    }
}
