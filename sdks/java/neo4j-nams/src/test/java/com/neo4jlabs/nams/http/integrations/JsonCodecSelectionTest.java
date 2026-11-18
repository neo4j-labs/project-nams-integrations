package com.neo4jlabs.nams.http.integrations;

import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.stubFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.verify;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.json.JsonMapper;
import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import com.neo4jlabs.nams.MemoryClient;
import com.neo4jlabs.nams.MemoryClientConfiguration;
import com.neo4jlabs.nams.conversation.MessageRole;
import com.neo4jlabs.nams.conversation.NewMessage;
import com.neo4jlabs.nams.testsupport.OpenApiContract;
import io.github.netmikey.logunit.api.LogCapturer;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.RegisterExtension;

// The tagged executions run this class alone in a fresh JVM, so its first exchange carries the class loading of the
// client and WireMock, and its time depends on the machine's load; the limit only stops a hung exchange.
@WireMockTest
@Timeout(value = 2, unit = TimeUnit.MINUTES)
class JsonCodecSelectionTest {
    @RegisterExtension
    final LogCapturer logs = LogCapturer.create().captureForType(MemoryClient.class);

    @Test
    void bothMajorsPreferJackson3(WireMockRuntimeInfo server) throws Exception {
        assertThat(Class.forName("com.fasterxml.jackson.databind.json.JsonMapper"))
                .isNotNull();
        assertThat(Class.forName("tools.jackson.databind.json.JsonMapper")).isNotNull();
        var id = stubReadAndWrite();
        var client = MemoryClient.create(configuration(server).build());

        assertReadAndWrite(client, id);

        logs.assertContains("event=client.initialized transport=jdk-http json=jackson3");
    }

    @Test
    @Tag("jackson2-only")
    void jackson2Only(WireMockRuntimeInfo server) throws Exception {
        assertThat(Class.forName("com.fasterxml.jackson.databind.json.JsonMapper"))
                .isNotNull();
        assertClassAbsent("tools.jackson.databind.json.JsonMapper");
        assertClassAbsent("tools.jackson.core.JsonFactory");
        var id = stubReadAndWrite();
        var client = MemoryClient.create(configuration(server).build());

        assertReadAndWrite(client, id);

        logs.assertContains("event=client.initialized transport=jdk-http json=jackson2");
    }

    @Test
    @Tag("broken-jackson3")
    void brokenJackson3FallsBackToJackson2(WireMockRuntimeInfo server) throws Exception {
        // Check the resource without linking databind to its deliberately absent core.
        assertThat(getClass().getClassLoader().getResource("tools/jackson/databind/json/JsonMapper.class"))
                .isNotNull();
        assertClassAbsent("tools.jackson.core.JsonFactory");
        assertThat(Class.forName("com.fasterxml.jackson.databind.json.JsonMapper"))
                .isNotNull();
        var id = stubReadAndWrite();
        var client = MemoryClient.create(configuration(server).build());

        assertReadAndWrite(client, id);

        logs.assertContains("event=client.initialized transport=jdk-http json=jackson2");
    }

    private static MemoryClientConfiguration.Builder configuration(WireMockRuntimeInfo server) {
        return MemoryClientConfiguration.builder().apiKey("workspace-key").baseUrl(server.getHttpBaseUrl() + "/v1");
    }

    private static void assertClassAbsent(String className) {
        assertThatThrownBy(() -> Class.forName(className)).isInstanceOf(ClassNotFoundException.class);
    }

    private static UUID stubReadAndWrite() throws Exception {
        var response = OpenApiContract.response("get", "/v1/conversations/{id}");
        var id = UUID.fromString(JsonMapper.builder()
                .build()
                .readTree(response.build().getBody())
                .get("id")
                .asText());
        var path = "/v1/conversations/" + id;
        stubFor(get(urlEqualTo(path)).willReturn(response));
        stubFor(post(urlEqualTo(path + "/messages"))
                .willReturn(OpenApiContract.response("post", "/v1/conversations/{id}/messages")));
        return id;
    }

    private static void assertReadAndWrite(MemoryClient client, UUID id) throws Exception {
        var conversation = client.shortTerm().getConversationMetadata(id).get();
        var message = conversation.addMessage(NewMessage.user("zażółć")).get();
        assertThat(conversation.id()).isEqualTo(id);
        assertThat(message.role()).isEqualTo(MessageRole.USER);

        var path = "/v1/conversations/" + id;
        verify(getRequestedFor(urlEqualTo(path)).withHeader("Authorization", equalTo("Bearer workspace-key")));
        verify(postRequestedFor(urlEqualTo(path + "/messages"))
                .withHeader("Authorization", equalTo("Bearer workspace-key"))
                .withRequestBody(matchingJsonPath("$.role", equalTo("user")))
                .withRequestBody(matchingJsonPath("$.content", equalTo("zażółć"))));
        OpenApiContract.assertEveryExchangeMatchesTheContract();
        OpenApiContract.assertOnlyDeclaredRequestProperties();
    }
}
