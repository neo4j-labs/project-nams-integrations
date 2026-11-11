package com.neo4jlabs.nams.http;

import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import com.neo4jlabs.nams.MemoryClient;
import com.neo4jlabs.nams.MemoryClientConfiguration;
import com.neo4jlabs.nams.conversation.CreateConversation;
import com.neo4jlabs.nams.conversation.ListConversations;
import com.neo4jlabs.nams.conversation.Message;
import com.neo4jlabs.nams.conversation.MessageRole;
import com.neo4jlabs.nams.conversation.NewMessage;
import com.neo4jlabs.nams.entity.Entity;
import com.neo4jlabs.nams.entity.EntitySearch;
import com.neo4jlabs.nams.exception.MemoryClientException;
import com.neo4jlabs.nams.exception.MemoryServiceException;
import com.neo4jlabs.nams.exception.NotSupportedException;
import com.neo4jlabs.nams.exception.ResponseDecodingException;
import com.neo4jlabs.nams.reasoning.NewReasoningStep;
import com.neo4jlabs.nams.reasoning.NewToolCall;
import com.neo4jlabs.nams.reasoning.ToolCall;
import com.neo4jlabs.nams.reasoning.ToolCallStatus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.junitpioneer.jupiter.ClearEnvironmentVariable;

import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import java.util.stream.Stream;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.neo4jlabs.nams.testsupport.TestAwaitSupport.await;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@WireMockTest
@ClearEnvironmentVariable(key = "MEMORY_API_KEY")
@ClearEnvironmentVariable(key = "MEMORY_ENDPOINT")
class BridgeTransportTest {
    private static final UUID CONVERSATION = UUID.fromString("a2f55d70-838f-4c41-ae7d-dad30fd25720");
    private static final UUID MESSAGE = UUID.fromString("3b3af5b6-2bff-41fc-bdb2-c72e63822d47");
    private static final UUID OTHER_MESSAGE = UUID.fromString("0e8b6c63-1b9a-4b55-9c1e-6a0f41d2f6aa");

    @Test
    void addMessagePostsTheBridgeMethodWithTheConversationAsSession(WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/add_message")).willReturn(okJson("""
                {"id":"%s","role":"user","content":"hello","timestamp":"2026-11-09T10:00:00Z",
                 "embedding":null,"metadata":{"source":"bridge"}}
                """.formatted(MESSAGE))));

        var message = await(bridge(server).addMessage(CONVERSATION,
                new NewMessage(MessageRole.USER, "hello", Map.of("source", "test"))));

        assertThat(message).usingRecursiveComparison()
                .isEqualTo(new Message(MESSAGE, MessageRole.USER, "hello", Map.of("source", "bridge")));
        verify(postRequestedFor(urlEqualTo("/add_message"))
                .withHeader("Content-Type", equalTo("application/json"))
                .withRequestBody(equalToJson("""
                        {"session_id":"%s","role":"user","content":"hello","metadata":{"source":"test"}}
                        """.formatted(CONVERSATION))));
    }

    @Test
    void messagesReadTheBridgeConversationNewestFirst(WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/get_conversation")).willReturn(okJson("""
                {"id":"%s","session_id":"%s","title":null,"created_at":"2026-11-09T10:00:00Z",
                 "updated_at":null,"messages":[
                   {"id":"%s","role":"user","content":"first","timestamp":"2026-11-09T10:00:00Z","metadata":{}},
                   {"id":"%s","role":"assistant","content":"second","timestamp":"2026-11-09T10:00:01Z","metadata":{}}]}
                """.formatted(UUID.randomUUID(), CONVERSATION, MESSAGE, OTHER_MESSAGE))));

        var messages = await(bridge(server).messages(CONVERSATION, 2));

        assertThat(messages).extracting(Message::content).containsExactly("second", "first");
        assertThat(messages).extracting(Message::id).containsExactly(OTHER_MESSAGE, MESSAGE);
        verify(postRequestedFor(urlEqualTo("/get_conversation"))
                .withRequestBody(equalToJson("{\"session_id\":\"%s\",\"limit\":2}".formatted(CONVERSATION))));
    }

    @Test
    void listConversationsReadsBridgeSessionsAsConversations(WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/list_sessions")).willReturn(okJson("""
                [{"session_id":"%s","message_count":3,"created_at":"2026-11-09T10:00:00+00:00",
                  "updated_at":null,"title":"ignored"}]
                """.formatted(CONVERSATION))));

        var conversations = await(bridge(server).listConversations(new ListConversations(25)));

        assertThat(conversations).singleElement().satisfies(conversation -> {
            assertThat(conversation.id()).isEqualTo(CONVERSATION);
            assertThat(conversation.messageCount()).contains(3L);
            assertThat(conversation.createdAt()).contains(Instant.parse("2026-11-09T10:00:00Z"));
            assertThat(conversation.updatedAt()).isEmpty();
            assertThat(conversation.userId()).isEmpty();
            assertThat(conversation.metadata()).isEmpty();
        });
        verify(postRequestedFor(urlEqualTo("/list_sessions")).withRequestBody(equalToJson("{\"limit\":25}")));
    }

    @Test
    void bridgeTimestampsWithoutAnOffsetAreUtc(WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/list_sessions")).willReturn(okJson("""
                [{"session_id":"%s","message_count":1,"created_at":"2026-11-09T10:00:00.123456",
                  "updated_at":"2026-11-09T12:00:00+02:00"}]
                """.formatted(CONVERSATION))));

        var conversation = await(bridge(server).listConversations(new ListConversations(1))).get(0);

        assertThat(conversation.createdAt()).contains(Instant.parse("2026-11-09T10:00:00.123456Z"));
        assertThat(conversation.updatedAt()).contains(Instant.parse("2026-11-09T10:00:00Z"));
    }

    @Test
    void deleteConversationClearsTheBridgeSession(WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/clear_session")).willReturn(noContent()));

        assertThat(await(bridge(server).deleteConversation(CONVERSATION))).isNull();

        verify(postRequestedFor(urlEqualTo("/clear_session"))
                .withRequestBody(equalToJson("{\"session_id\":\"%s\"}".formatted(CONVERSATION))));
    }

    @Test
    void getConversationReadsTheBridgeConversationUnderTheRequestedIdentity(WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/get_conversation")).willReturn(okJson("""
                {"id":"%s","session_id":"%s","title":"Trip","created_at":"2026-11-09T10:00:00Z",
                 "updated_at":"2026-11-09T10:05:00Z","messages":[]}
                """.formatted(UUID.randomUUID(), CONVERSATION))));

        var conversation = await(bridge(server).getConversation(CONVERSATION));

        assertThat(conversation.id()).isEqualTo(CONVERSATION);
        assertThat(conversation.title()).contains("Trip");
        assertThat(conversation.createdAt()).contains(Instant.parse("2026-11-09T10:00:00Z"));
        assertThat(conversation.updatedAt()).contains(Instant.parse("2026-11-09T10:05:00Z"));
        verify(postRequestedFor(urlEqualTo("/get_conversation"))
                .withRequestBody(equalToJson("{\"session_id\":\"%s\"}".formatted(CONVERSATION))));
    }

    @Test
    void searchEntitiesPostsTheQueryAndLimit(WireMockRuntimeInfo server) {
        var entity = UUID.randomUUID();
        stubFor(post(urlEqualTo("/search_entities")).willReturn(okJson("""
                [{"id":"%s","name":"Acme","type":"ORGANIZATION","subtype":null,"description":"A company",
                  "embedding":[0.1],"canonical_name":null,"created_at":"2026-11-09T10:00:00Z"}]
                """.formatted(entity))));

        var entities = await(bridge(server).searchEntities(new EntitySearch("Acme", 5)));

        assertThat(entities).singleElement().usingRecursiveComparison()
                .isEqualTo(new Entity(entity, "Acme", "ORGANIZATION", "A company"));
        verify(postRequestedFor(urlEqualTo("/search_entities"))
                .withRequestBody(equalToJson("{\"query\":\"Acme\",\"limit\":5}")));
    }

    @Test
    void recordToolCallSendsThePayloadsAsJson(WireMockRuntimeInfo server) {
        var step = UUID.randomUUID();
        var call = UUID.randomUUID();
        stubFor(post(urlEqualTo("/record_tool_call")).willReturn(okJson("""
                {"id":"%s","tool_name":"weather","arguments":{"city":"Paris"},"result":{"temp":21},
                 "status":"failure","duration_ms":150,"error":null}
                """.formatted(call))));

        var recorded = await(bridge(server).recordToolCall(step, NewToolCall.builder("weather", "{\"city\":\"Paris\"}")
                .output("{\"temp\":21}").status(ToolCallStatus.FAILURE).duration(Duration.ofMillis(150)).build()));

        assertThat(recorded).usingRecursiveComparison().isEqualTo(new ToolCall(call, step, "weather",
                "{\"city\":\"Paris\"}", "{\"temp\":21}", ToolCallStatus.FAILURE, Duration.ofMillis(150), null));
        verify(postRequestedFor(urlEqualTo("/record_tool_call")).withRequestBody(equalToJson("""
                {"step_id":"%s","tool_name":"weather","arguments":{"city":"Paris"},"result":{"temp":21},
                 "status":"failure","duration_ms":150}
                """.formatted(step))));
    }

    @ParameterizedTest
    @ValueSource(strings = {"not json", "[\"a\"]", "42"})
    void recordToolCallNeedsAJsonObjectInputForTheBridgeArguments(String input, WireMockRuntimeInfo server) {
        var future = bridge(server).recordToolCall(UUID.randomUUID(), NewToolCall.builder("weather", input).build());

        assertThatThrownBy(() -> await(future)).isExactlyInstanceOf(MemoryClientException.class)
                .hasMessage("recordToolCall could not encode request JSON");
        assertThat(getAllServeEvents()).isEmpty();
    }

    @Test
    void messagesWithoutALimitLetTheBridgeChoose(WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/get_conversation")).willReturn(okJson("{\"messages\":[]}")));

        assertThat(await(bridge(server).messages(CONVERSATION))).isEmpty();

        verify(postRequestedFor(urlEqualTo("/get_conversation"))
                .withRequestBody(equalToJson("{\"session_id\":\"%s\"}".formatted(CONVERSATION))));
    }

    @ParameterizedTest
    @ValueSource(ints = {401, 501})
    void bridgeErrorsKeepTheirStatusAndMessage(int status, WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/add_message")).willReturn(aResponse().withStatus(status)
                .withHeader("Content-Type", "application/json").withBody("{\"error\":\"KeyError: 'role'\"}")));

        var future = bridge(server).addMessage(CONVERSATION, NewMessage.user("hello"));

        assertThatThrownBy(() -> await(future)).isInstanceOfSatisfying(MemoryServiceException.class, failure -> {
            assertThat(failure.operation()).isEqualTo("addMessage");
            assertThat(failure.statusCode()).isEqualTo(status);
            assertThat(failure.responseBodyExcerpt()).isEqualTo("{\"error\":\"KeyError: 'role'\"}");
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"messages\":null}", "[]"})
    void aConversationWithoutMessagesFailsDecoding(String body, WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/get_conversation")).willReturn(okJson(body)));

        assertThatThrownBy(() -> await(bridge(server).messages(CONVERSATION)))
                .isInstanceOf(ResponseDecodingException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"[{\"session_id\":\"tck-session-alpha\",\"message_count\":1}]", "[{\"message_count\":1}]"})
    void aSessionThatIsNotAConversationIdentityFailsDecoding(String body, WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/list_sessions")).willReturn(okJson(body)));

        assertThatThrownBy(() -> await(bridge(server).listConversations(new ListConversations(10))))
                .isInstanceOf(ResponseDecodingException.class);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("hostedOnlyOperations")
    void hostedOnlyOperationsFailWithoutARequest(String operation, Function<MemoryClient, CompletableFuture<?>> call,
            WireMockRuntimeInfo server) {
        var future = call.apply(bridge(server));

        assertThatThrownBy(() -> await(future)).isInstanceOfSatisfying(NotSupportedException.class, failure -> {
            assertThat(failure.operation()).isEqualTo(operation);
            assertThat(failure).hasMessageContaining("bridge transport");
        });
        assertThat(getAllServeEvents()).isEmpty();
    }

    static Stream<Arguments> hostedOnlyOperations() {
        var step = UUID.randomUUID();
        return Stream.of(
                operation("createConversation", client -> client.createConversation(new CreateConversation("alice"))),
                operation("addMessages", client -> client.addMessages(CONVERSATION, List.of(NewMessage.user("hi")))),
                operation("context", client -> client.context(CONVERSATION)),
                operation("recordStep", client -> client.recordStep(CONVERSATION,
                        new NewReasoningStep("why", "act", null))),
                operation("trace", client -> client.trace(CONVERSATION)),
                operation("explainReasoningStep", client -> client.explainReasoningStep(step)),
                operation("deleteUserMemory", client -> client.deleteUserMemory("alice")),
                operation("listConversations", client -> client.listConversations(new ListConversations(10, "alice"))),
                operation("searchEntities", client -> client.searchEntities(new EntitySearch("Acme", "ORGANIZATION"))));
    }

    @Test
    void hostedOnlyOperationsKeepTheirDocumentedArgumentChecks(WireMockRuntimeInfo server) {
        var client = bridge(server);

        assertThatThrownBy(() -> client.addMessages(CONVERSATION, null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> client.addMessages(CONVERSATION, Arrays.asList(NewMessage.user("hi"), null)))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> client.deleteUserMemory(null))
                .isInstanceOf(NullPointerException.class).hasMessage("userId");
        assertThatThrownBy(() -> client.deleteUserMemory(" "))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("userId must not be blank");
        assertThat(getAllServeEvents()).isEmpty();
    }

    private static Arguments operation(String name, Function<MemoryClient, CompletableFuture<?>> call) {
        return Arguments.of(name, call);
    }

    private static MemoryClient bridge(WireMockRuntimeInfo server) {
        return MemoryClient.create(MemoryClientConfiguration.builder()
                .baseUrl(server.getHttpBaseUrl()).build());
    }
}
