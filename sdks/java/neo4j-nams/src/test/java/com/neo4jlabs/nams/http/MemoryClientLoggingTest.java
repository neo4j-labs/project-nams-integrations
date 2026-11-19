package com.neo4jlabs.nams.http;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.delete;
import static com.github.tomakehurst.wiremock.client.WireMock.deleteRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getAllServeEvents;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.stubFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.verify;
import static com.neo4jlabs.nams.testsupport.TestAwaitSupport.await;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.github.tomakehurst.wiremock.http.Fault;
import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import com.neo4jlabs.nams.MemoryClient;
import com.neo4jlabs.nams.MemoryClientConfiguration;
import com.neo4jlabs.nams.conversation.CreateConversation;
import com.neo4jlabs.nams.conversation.ListConversations;
import com.neo4jlabs.nams.conversation.NewMessage;
import com.neo4jlabs.nams.entity.EntitySearch;
import com.neo4jlabs.nams.exception.MemoryClientException;
import com.neo4jlabs.nams.exception.MemoryServiceException;
import com.neo4jlabs.nams.exception.MissingJsonCodecException;
import com.neo4jlabs.nams.exception.ResponseDecodingException;
import com.neo4jlabs.nams.http.internal.HttpTransports;
import com.neo4jlabs.nams.reasoning.NewAgentStep;
import com.neo4jlabs.nams.reasoning.NewToolCall;
import com.neo4jlabs.nams.testsupport.OpenApiContract;
import java.io.File;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

@WireMockTest
class MemoryClientLoggingTest {
    private static final UUID ID = UUID.fromString("00000000-0000-0000-0000-000000000001");

    @Test
    void malformedSuccessIsReportedAsADecodingFailure(WireMockRuntimeInfo wireMock) throws Exception {
        stubFor(get(urlEqualTo("/v1/conversations?limit=20"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withHeader("x-request-id", "req-decode")
                        .withBody("{invalid-json-secret")));
        var sink = new RecordingClientLogger(System.Logger.Level.DEBUG);
        var client = new HttpMemoryClient(
                URI.create(wireMock.getHttpBaseUrl() + "/v1"),
                "api-key-secret",
                HttpTransports.select(HttpClient.newHttpClient()),
                new Jackson3JsonCodec(),
                new ClientLogging(sink));
        assertThatThrownBy(() -> await(client.shortTerm().listConversations(new ListConversations(20, null))))
                .isInstanceOf(ResponseDecodingException.class);
        var events = sink.awaitEvents(3);
        assertThat(events.get(2).message())
                .contains(
                        "outcome=failure",
                        "status=200",
                        "phase=decode",
                        "requestId=req-decode",
                        "errorType=ResponseDecodingException");
        assertThat(events.toString()).doesNotContain("outcome=success", "api-key-secret", "invalid-json-secret");
        assertThat(events.subList(1, 3).toString()).doesNotContain(wireMock.getHttpBaseUrl());
    }

    @ParameterizedTest
    @ValueSource(strings = {"DEBUG", "INFO"})
    void initializationIsLocalAndInfoOnly(String threshold, WireMockRuntimeInfo server) {
        var sink = new RecordingClientLogger(System.Logger.Level.valueOf(threshold));
        client(server, sink);
        assertThat(sink.entries())
                .containsExactly(new RecordingClientLogger.Entry(
                        System.Logger.Level.INFO,
                        "event=client.initialized transport=jdk-http json=jackson3 baseUrl=" + server.getHttpBaseUrl()
                                + "/v1"));
        assertThat(getAllServeEvents()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"DEBUG", "INFO"})
    void emptyListCountsAndRespectsThreshold(String threshold, WireMockRuntimeInfo server) throws Exception {
        stubFor(get(urlEqualTo("/v1/conversations?limit=20")).willReturn(okJson("{\"conversations\":[]}")));
        var sink = new RecordingClientLogger(System.Logger.Level.valueOf(threshold));
        assertThat(await(client(server, sink).shortTerm().listConversations(new ListConversations(20, null)))
                        .conversations())
                .isEmpty();
        if (threshold.equals("DEBUG")) {
            terminal(sink, "listConversations", "resultCount=0", "status=200");
        } else {
            assertThat(sink.entries()).hasSize(1);
        }
        assertContract();
    }

    @Test
    void bulkMessagesCountsWithoutPayload(WireMockRuntimeInfo server) throws Exception {
        stubFor(post(urlEqualTo("/v1/conversations/" + ID + "/messages/bulk"))
                .willReturn(okJson("{\"messages\":[{\"id\":\"" + ID
                                + "\",\"role\":\"user\",\"content\":\"response-secret\"}," + "{\"id\":\"" + ID
                                + "\",\"role\":\"assistant\",\"content\":\"response-secret\"}]}")
                        .withStatus(201)));
        var sink = debug();
        assertThat(await(client(server, sink)
                        .shortTerm()
                        .bulkAddMessages(
                                ID,
                                List.of(NewMessage.user("payload-secret"), NewMessage.assistant("payload-secret")))))
                .hasSize(2);
        terminal(sink, "bulkAddMessages", "resultCount=2");
        assertContract();
    }

    @Test
    void structuredResultsReportZeroCounts(WireMockRuntimeInfo server) throws Exception {
        stubFor(get(urlEqualTo("/v1/conversations/" + ID + "/context"))
                .willReturn(okJson("{\"reflections\":[],\"observations\":[],\"recentMessages\":[]}")));
        stubFor(get(urlEqualTo("/v1/reasoning/trace/" + ID))
                .willReturn(okJson("{\"conversationId\":\"" + ID + "\",\"steps\":[],\"toolCalls\":[]}")));
        stubFor(get(urlEqualTo("/v1/reasoning/explain/" + ID))
                .willReturn(okJson("{\"id\":\"" + ID + "\",\"toolCalls\":[],\"influencedEntities\":[]}")));
        var contextSink = debug();
        assertThat(await(client(server, contextSink).shortTerm().getContext(ID)).recentMessages())
                .isEmpty();
        terminal(contextSink, "getContext", "reflectionCount=0", "observationCount=0", "messageCount=0");
        var traceSink = debug();
        assertThat(await(client(server, traceSink).reasoning().getTraceByConversation(ID))
                        .steps())
                .isEmpty();
        terminal(traceSink, "getTraceByConversation", "stepCount=0", "toolCallCount=0");
        var explainSink = debug();
        assertThat(await(client(server, explainSink).reasoning().explainStep(ID))
                        .toolCalls())
                .isEmpty();
        terminal(explainSink, "explainStep", "toolCallCount=0", "entityCount=0");
        assertContract();
    }

    @Test
    void deleteCompletesWithoutDecoding(WireMockRuntimeInfo server) throws Exception {
        stubFor(delete(urlEqualTo("/v1/conversations/" + ID))
                .willReturn(aResponse().withStatus(204)));
        var sink = debug();
        assertThat(await(client(server, sink).shortTerm().deleteConversation(ID)))
                .isNull();
        assertThat(terminal(sink, "deleteConversation", "status=204")).doesNotContain("Count=", "phase=decode");
        // The published contract declares 200 only; 204 deliberately exercises empty-body compatibility.
        verify(1, deleteRequestedFor(urlEqualTo("/v1/conversations/" + ID)));
    }

    @Test
    void declaredDeleteResponseMatchesContract(WireMockRuntimeInfo server) throws Exception {
        stubFor(delete(urlEqualTo("/v1/conversations/" + ID))
                .willReturn(OpenApiContract.response("delete", "/v1/conversations/{id}")));
        var sink = debug();
        assertThat(await(client(server, sink).shortTerm().deleteConversation(ID)))
                .isNull();
        terminal(sink, "deleteConversation", "outcome=success", "status=200");
        assertContract();
    }

    @ParameterizedTest
    @CsvSource({
        "401, AuthenticationException",
        "403, ForbiddenException",
        "404, MemoryServiceException",
        "429, RateLimitException",
        "503, ServiceUnavailableException"
    })
    void serviceFailuresRetainCallerDiagnosticsAndAwaitIdentity(
            int status, String errorType, WireMockRuntimeInfo server) throws Exception {
        stubFor(get(urlEqualTo("/v1/conversations?limit=20"))
                .willReturn(aResponse()
                        .withStatus(status)
                        .withHeader("Content-Type", "application/json")
                        .withHeader("x-secret", "header-secret")
                        .withHeader("x-request-id", "req-http")
                        .withBody("body-secret")));
        var sink = debug();
        var future = client(server, sink).shortTerm().listConversations(new ListConversations(20, null));
        var failure = catchThrowable(() -> await(future));
        assertThat(failure).isInstanceOf(MemoryServiceException.class);
        var service = (MemoryServiceException) failure;
        assertThat(service.statusCode()).isEqualTo(status);
        assertThat(service.responseHeaders()).containsEntry("x-secret", List.of("header-secret"));
        assertThat(service.responseBodyExcerpt()).isEqualTo("body-secret");
        assertThatThrownBy(() -> MemoryClient.await(future, Duration.ofSeconds(5)))
                .isSameAs(failure);
        terminal(
                sink,
                "listConversations",
                "outcome=failure",
                "phase=http",
                "status=" + status,
                "requestId=req-http",
                "errorType=" + errorType);
        assertThat(sink.entries()).hasSize(3);
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"conversations\":[{\"id\":\"invalid-uuid-secret\"}]}"})
    void invalidDomainResponseIsDecodingFailure(String body, WireMockRuntimeInfo server) throws Exception {
        stubFor(get(urlEqualTo("/v1/conversations?limit=20")).willReturn(okJson(body)));
        var sink = debug();
        assertThatThrownBy(() ->
                        await(client(server, sink).shortTerm().listConversations(new ListConversations(20, null))))
                .isInstanceOf(ResponseDecodingException.class);
        assertThat(terminal(sink, "listConversations", "phase=decode", "outcome=failure"))
                .doesNotContain("outcome=success", "invalid-uuid-secret");
    }

    @Test
    void encodingFailureRemainsAsynchronousAndKeepsCause(WireMockRuntimeInfo server) throws Exception {
        var original = new IllegalArgumentException("encode-secret");
        JsonCodec codec = new JsonCodec() {
            @Override
            public String name() {
                return "jackson3";
            }

            @Override
            public byte[] encode(Object value) {
                throw original;
            }

            @Override
            public <T> T decode(byte[] json, Class<T> type) {
                return new Jackson3JsonCodec().decode(json, type);
            }
        };
        var sink = debug();
        var client = new HttpMemoryClient(
                URI.create(server.getHttpBaseUrl() + "/v1"),
                "api-key-secret",
                HttpTransports.select(HttpClient.newHttpClient()),
                codec,
                new ClientLogging(sink));
        var future = client.shortTerm().createConversation(new CreateConversation(null));
        assertThat(catchThrowable(() -> await(future)))
                .isInstanceOf(MemoryClientException.class)
                .hasCause(original);
        terminal(sink, "createConversation", "phase=encode", "outcome=failure");
        assertThat(getAllServeEvents()).isEmpty();
    }

    @Test
    void droppedConnectionReportsTransportFailure(WireMockRuntimeInfo server) throws Exception {
        stubFor(get(urlEqualTo("/v1/conversations?limit=20"))
                .willReturn(aResponse().withFault(Fault.EMPTY_RESPONSE)));
        var sink = debug();
        var future = client(server, sink).shortTerm().listConversations(new ListConversations(20, null));
        assertThatThrownBy(() -> future.get(5, TimeUnit.SECONDS)).hasCauseInstanceOf(MemoryClientException.class);
        assertThat(terminal(sink, "listConversations", "phase=transport", "outcome=failure"))
                .doesNotContain("status=", "requestId=");
    }

    @ParameterizedTest
    @ValueSource(strings = {"get", "post", "delete"})
    void transportFailureCompletesTheFutureExceptionally(String method) throws Exception {
        var sink = debug();
        var original = new IllegalStateException("send-secret");
        HttpTransport transport = new HttpTransport() {
            @Override
            public String name() {
                return "jdk-http";
            }

            @Override
            public CompletableFuture<HttpResult> send(HttpCall call) {
                throw original;
            }
        };
        var client = new HttpMemoryClient(
                URI.create("https://endpoint-secret/v1"),
                "api-key-secret",
                transport,
                new Jackson3JsonCodec(),
                new ClientLogging(sink));
        record RequestCase(String operation, Supplier<CompletableFuture<?>> invoke) {}
        var requestCase = switch (method) {
            case "post" ->
                new RequestCase(
                        "createConversation",
                        () -> client.shortTerm().createConversation(new CreateConversation(null)));
            case "delete" ->
                new RequestCase("deleteConversation", () -> client.shortTerm().deleteConversation(ID));
            default ->
                new RequestCase(
                        "listConversations",
                        () -> client.shortTerm().listConversations(new ListConversations(20, null)));
        };
        var future = requestCase.invoke().get();
        assertThatThrownBy(() -> await(future)).isInstanceOf(MemoryClientException.class);
        assertThat(catchThrowable(() -> await(future))).hasCause(original);
        terminal(
                sink, requestCase.operation(), "phase=transport", "outcome=failure", "errorType=MemoryClientException");
    }

    @Test
    void invalidLimitDoesNotStartOperation(WireMockRuntimeInfo server) {
        var sink = debug();
        var client = client(server, sink);
        assertThatThrownBy(() -> client.shortTerm().getConversation(ID, 0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("limit must be between 1 and 200");
        assertThat(sink.entries()).hasSize(1);
        assertThat(getAllServeEvents()).isEmpty();
    }

    // Each probe starts a JVM, whose start-up time depends on the machine's load; the limit only stops a hung probe.
    @Test
    @Timeout(value = 2, unit = TimeUnit.MINUTES)
    void factoryLogsOnlySuccessfulConstruction() throws Exception {
        var classpath = System.getProperty("surefire.test.class.path", System.getProperty("java.class.path"));
        var success = probe(classpath, "success");
        assertThat(success)
                .contains(
                        "constructed",
                        " INFO ",
                        "com.neo4jlabs.nams.MemoryClient - event=client.initialized transport=jdk-http json=jackson3");
        assertThat(success.lines().filter(line -> line.contains("event=client.initialized")))
                .hasSize(1);
        assertThat(success).contains("baseUrl=https://memory.test/v1").doesNotContain("operation.started", "probe-key");
        assertThat(probe(classpath, "blank-key"))
                .contains("IllegalArgumentException")
                .doesNotContain("client.initialized");
        assertThat(probe(classpath, "null-endpoint"))
                .contains("NullPointerException")
                .doesNotContain("client.initialized");
        var restricted = Path.of(MemoryClient.class
                        .getProtectionDomain()
                        .getCodeSource()
                        .getLocation()
                        .toURI())
                + File.pathSeparator
                + Path.of(FactoryProbe.class
                        .getProtectionDomain()
                        .getCodeSource()
                        .getLocation()
                        .toURI());
        assertThat(probe(restricted, "success"))
                .contains("MissingJsonCodecException")
                .doesNotContain("client.initialized");
    }

    @Test
    void createConversationUsesConstantName(WireMockRuntimeInfo server) throws Exception {
        stubFor(post(urlEqualTo("/v1/conversations"))
                .willReturn(OpenApiContract.response("post", "/v1/conversations")));
        var sink = debug();
        assertThat(await(client(server, sink).shortTerm().createConversation(new CreateConversation(null))))
                .isNotNull();
        terminal(sink, "createConversation", "outcome=success");
        assertContract();
    }

    @Test
    void getConversationMetadataUsesConstantName(WireMockRuntimeInfo server) throws Exception {
        stubFor(get(urlEqualTo("/v1/conversations/" + ID))
                .willReturn(OpenApiContract.response("get", "/v1/conversations/{id}")));
        var sink = debug();
        assertThat(await(client(server, sink).shortTerm().getConversationMetadata(ID)))
                .isNotNull();
        terminal(sink, "getConversationMetadata", "outcome=success");
        assertContract();
    }

    @Test
    void searchEntitiesUsesConstantName(WireMockRuntimeInfo server) throws Exception {
        stubFor(post(urlEqualTo("/v1/entities/search"))
                .willReturn(OpenApiContract.response("post", "/v1/entities/search")));
        var sink = debug();
        assertThat(await(client(server, sink)
                        .longTerm()
                        .searchEntities(new EntitySearch("payload-secret", null, 10, null))))
                .isNotNull();
        terminal(sink, "searchEntities", "outcome=success");
        assertContract();
    }

    @Test
    void addMessageUsesConstantName(WireMockRuntimeInfo server) throws Exception {
        stubFor(post(urlEqualTo("/v1/conversations/" + ID + "/messages"))
                .willReturn(OpenApiContract.response("post", "/v1/conversations/{id}/messages")));
        var sink = debug();
        assertThat(await(client(server, sink).shortTerm().addMessage(ID, NewMessage.user("payload-secret"))))
                .isNotNull();
        terminal(sink, "addMessage", "outcome=success");
        assertContract();
    }

    @Test
    void getConversationUsesConstantName(WireMockRuntimeInfo server) throws Exception {
        stubFor(get(urlEqualTo("/v1/conversations/" + ID + "/messages"))
                .willReturn(OpenApiContract.response("get", "/v1/conversations/{id}/messages")));
        var sink = debug();
        assertThat(await(client(server, sink).shortTerm().getConversation(ID))).isNotNull();
        terminal(sink, "getConversation", "outcome=success");
        assertContract();
    }

    @Test
    void limitedGetConversationUsesConstantName(WireMockRuntimeInfo server) throws Exception {
        stubFor(get(urlEqualTo("/v1/conversations/" + ID + "/messages?limit=20"))
                .willReturn(OpenApiContract.response("get", "/v1/conversations/{id}/messages")));
        var sink = debug();
        assertThat(await(client(server, sink).shortTerm().getConversation(ID, 20)))
                .isNotNull();
        terminal(sink, "getConversation", "outcome=success");
        assertContract();
    }

    @Test
    void recordStepUsesConstantName(WireMockRuntimeInfo server) throws Exception {
        stubFor(post(urlEqualTo("/v1/reasoning/steps"))
                .willReturn(OpenApiContract.response("post", "/v1/reasoning/steps")));
        var sink = debug();
        assertThat(await(client(server, sink)
                        .reasoning()
                        .recordStep(ID, new NewAgentStep("payload-secret", "payload-secret"))))
                .isNotNull();
        terminal(sink, "recordStep", "outcome=success");
        assertContract();
    }

    @Test
    void recordToolCallUsesConstantName(WireMockRuntimeInfo server) throws Exception {
        stubFor(post(urlEqualTo("/v1/reasoning/tool-calls"))
                .willReturn(OpenApiContract.response("post", "/v1/reasoning/tool-calls")));
        var sink = debug();
        assertThat(await(client(server, sink)
                        .reasoning()
                        .recordToolCall(
                                ID,
                                NewToolCall.builder("payload-secret", "payload-secret")
                                        .build())))
                .isNotNull();
        terminal(sink, "recordToolCall", "outcome=success");
        assertContract();
    }

    private static RecordingClientLogger debug() {
        return new RecordingClientLogger(System.Logger.Level.DEBUG);
    }

    private static HttpMemoryClient client(WireMockRuntimeInfo server, RecordingClientLogger sink) {
        return new HttpMemoryClient(
                URI.create(server.getHttpBaseUrl() + "/v1"),
                "api-key-secret",
                HttpTransports.select(HttpClient.newHttpClient()),
                new Jackson3JsonCodec(),
                new ClientLogging(sink));
    }

    private static String terminal(RecordingClientLogger sink, String operation, String... fields) throws Exception {
        var events = sink.awaitEvents(3);
        assertThat(events).hasSize(3);
        assertThat(events.get(0).level()).isEqualTo(System.Logger.Level.INFO);
        assertThat(events.subList(1, 3)).allSatisfy(event -> {
            assertThat(event.level()).isEqualTo(System.Logger.Level.DEBUG);
            assertThat(event.message()).contains("operation=" + operation + " ");
            assertThat(event.thrown()).isNull();
        });
        assertThat(events.get(1).message()).contains("event=operation.started");
        assertThat(events.get(2).message())
                .contains("event=operation.completed")
                .contains(fields);
        assertThat(events.toString())
                .doesNotContain(
                        "api-key-secret",
                        "payload-secret",
                        "response-secret",
                        "body-secret",
                        "header-secret",
                        "encode-secret",
                        "send-secret",
                        ID.toString());
        assertThat(events.subList(1, 3).toString()).doesNotContain("endpoint-secret");
        return events.get(2).message();
    }

    private static void assertContract() {
        OpenApiContract.assertEveryExchangeMatchesTheContract();
        OpenApiContract.assertOnlyDeclaredRequestProperties();
    }

    private static String probe(String classpath, String mode) throws Exception {
        // A file, not a pipe: reading a pipe ignores the interrupt that @Timeout sends, and an unread pipe can fill.
        var log = Files.createTempFile("factory-probe-", ".log");
        var process = new ProcessBuilder(
                        Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                        "-cp",
                        classpath,
                        FactoryProbe.class.getName(),
                        mode)
                .redirectErrorStream(true)
                .redirectOutput(log.toFile())
                .start();
        try {
            var exitValue = process.waitFor();
            var output = Files.readString(log);
            assertThat(exitValue).as(output).isZero();
            return output;
        } finally {
            if (process.isAlive()) {
                process.destroyForcibly();
            }
            Files.deleteIfExists(log);
        }
    }

    public static class FactoryProbe {
        public static void main(String[] args) {
            try {
                if (args[0].equals("blank-key")) {
                    MemoryClient.create(MemoryClientConfiguration.builder()
                            .baseUrl("https://memory.test/v1")
                            .apiKey(" ")
                            .build());
                } else if (args[0].equals("null-endpoint")) {
                    MemoryClient.create(MemoryClientConfiguration.builder()
                            .baseUrl(null)
                            .apiKey("probe-key")
                            .build());
                } else {
                    MemoryClient.create(MemoryClientConfiguration.builder()
                            .baseUrl("https://memory.test/v1")
                            .apiKey("probe-key")
                            .build());
                }
                System.out.println("constructed");
            } catch (IllegalArgumentException | NullPointerException | MissingJsonCodecException failure) {
                System.out.println(failure.getClass().getSimpleName());
            }
        }
    }
}
