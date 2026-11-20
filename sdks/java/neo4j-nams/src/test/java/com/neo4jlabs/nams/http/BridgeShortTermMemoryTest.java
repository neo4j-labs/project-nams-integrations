package com.neo4jlabs.nams.http;

import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.noContent;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.stubFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.verify;
import static com.neo4jlabs.nams.testsupport.TestAwaitSupport.await;
import static org.assertj.core.api.Assertions.assertThat;

import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import com.neo4jlabs.nams.MemoryClient;
import com.neo4jlabs.nams.MemoryClientConfiguration;
import com.neo4jlabs.nams.conversation.Conversation;
import com.neo4jlabs.nams.conversation.CreateConversation;
import com.neo4jlabs.nams.conversation.ListConversations;
import com.neo4jlabs.nams.conversation.Message;
import com.neo4jlabs.nams.conversation.MessageRole;
import com.neo4jlabs.nams.conversation.MessageSearch;
import com.neo4jlabs.nams.conversation.NewMessage;
import com.neo4jlabs.nams.conversation.Observation;
import com.neo4jlabs.nams.conversation.Reflection;
import com.neo4jlabs.nams.conversation.SessionInfo;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junitpioneer.jupiter.ClearEnvironmentVariable;

/** Short-term memory over the bridge: one Bridge Method per operation, with its snake_case body. */
@WireMockTest
@ClearEnvironmentVariable(key = "MEMORY_API_KEY")
@ClearEnvironmentVariable(key = "MEMORY_ENDPOINT")
class BridgeShortTermMemoryTest {
    private static final UUID SESSION = UUID.fromString("a2f55d70-838f-4c41-ae7d-dad30fd25720");
    private static final UUID FIRST = UUID.fromString("3b3af5b6-2bff-41fc-bdb2-c72e63822d47");
    private static final UUID SECOND = UUID.fromString("0e8b6c63-1b9a-4b55-9c1e-6a0f41d2f6aa");

    @Test
    void getConversationReadsTheSessionInInsertionOrder(WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/get_conversation"))
                .willReturn(okJson("""
                {"id":"%s","session_id":"%s","title":"Trip","created_at":"2026-11-09T10:00:00Z",
                 "updated_at":"2026-11-09T10:05:00Z","messages":[
                   {"id":"%s","role":"user","content":"first","timestamp":"2026-11-09T10:00:00Z","metadata":{}},
                   {"id":"%s","role":"assistant","content":"second","timestamp":"2026-11-09T10:00:01Z","metadata":{}}]}
                """.formatted(UUID.randomUUID(), SESSION, FIRST, SECOND))));

        var history = await(bridge(server).shortTerm().getConversation(SESSION, 2));

        assertThat(history.messages()).extracting(Message::content).containsExactly("first", "second");
        assertThat(history.conversation().id()).isEqualTo(SESSION);
        assertThat(history.conversation().title()).contains("Trip");
        assertThat(history.conversation().createdAt()).contains(Instant.parse("2026-11-09T10:00:00Z"));
        assertThat(history.conversation().updatedAt()).contains(Instant.parse("2026-11-09T10:05:00Z"));
        verify(postRequestedFor(urlEqualTo("/get_conversation"))
                .withRequestBody(equalToJson("{\"session_id\":\"%s\",\"limit\":2}".formatted(SESSION))));
    }

    @Test
    void getConversationWithoutALimitLetsTheBridgeChoose(WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/get_conversation")).willReturn(okJson("{\"messages\":[]}")));

        assertThat(await(bridge(server).shortTerm().getConversation(SESSION)).messages())
                .isEmpty();

        verify(postRequestedFor(urlEqualTo("/get_conversation"))
                .withRequestBody(equalToJson("{\"session_id\":\"%s\"}".formatted(SESSION))));
    }

    @Test
    void listSessionsPostsTheLimit(WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/list_sessions")).willReturn(okJson("""
                [{"session_id":"%s","message_count":3,"created_at":"2026-11-09T10:00:00+00:00","updated_at":null}]
                """.formatted(SESSION))));

        var sessions = await(bridge(server).shortTerm().listSessions(25));

        assertThat(sessions)
                .singleElement()
                .isEqualTo(new SessionInfo(SESSION, 3, Instant.parse("2026-11-09T10:00:00Z"), null));
        verify(postRequestedFor(urlEqualTo("/list_sessions")).withRequestBody(equalToJson("{\"limit\":25}")));
    }

    @Test
    void listSessionsAsksForAHundredByDefault(WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/list_sessions")).willReturn(okJson("[]")));

        assertThat(await(bridge(server).shortTerm().listSessions())).isEmpty();

        verify(postRequestedFor(urlEqualTo("/list_sessions")).withRequestBody(equalToJson("{\"limit\":100}")));
    }

    @Test
    void listConversationsPostsTheLimit(WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/list_conversations")).willReturn(okJson("""
                [{"id":"%s","session_id":"%s","title":"Trip","created_at":"2026-11-09T10:00:00Z",
                  "updated_at":null,"user_id":"alice","metadata":{"source":"tck"},"message_count":2}]
                """.formatted(UUID.randomUUID(), SESSION))));

        var conversations = await(bridge(server).shortTerm().listConversations(new ListConversations(25, null)))
                .conversations();

        assertThat(conversations).singleElement().satisfies(conversation -> {
            assertThat(conversation.id()).isEqualTo(SESSION);
            assertThat(conversation.userId()).contains("alice");
            assertThat(conversation.metadata()).isEqualTo(Map.of("source", "tck"));
            assertThat(conversation.title()).contains("Trip");
            assertThat(conversation.createdAt()).contains(Instant.parse("2026-11-09T10:00:00Z"));
            assertThat(conversation.messageCount()).contains(2L);
        });
        verify(postRequestedFor(urlEqualTo("/list_conversations")).withRequestBody(equalToJson("{\"limit\":25}")));
    }

    @Test
    void searchMessagesPostsTheQuerySessionLimitAndThreshold(WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/search_messages")).willReturn(okJson("""
                [{"id":"%s","role":"user","content":"Python is great","timestamp":"2026-11-09T10:00:00Z",
                  "metadata":{"source":"tck"}}]
                """.formatted(FIRST))));

        var found =
                await(bridge(server).shortTerm().searchMessages(new MessageSearch("Python", SESSION, 5, 0.5, null)));

        assertThat(found)
                .singleElement()
                .usingRecursiveComparison()
                .isEqualTo(new Message(FIRST, MessageRole.USER, "Python is great", Map.of("source", "tck")));
        verify(postRequestedFor(urlEqualTo("/search_messages")).withRequestBody(equalToJson("""
                {"query":"Python","session_id":"%s","limit":5,"threshold":0.5}
                """.formatted(SESSION))));
    }

    @Test
    void searchMessagesWithoutASessionSearchesEverySessionWithALimitOfTen(WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/search_messages")).willReturn(okJson("""
                [{"id":"%s","role":"user","content":"kept","score":0.9},
                 {"id":"%s","role":"user","content":"below the threshold","score":0.2}]
                """.formatted(FIRST, SECOND))));

        assertThat(await(bridge(server).shortTerm().searchMessages(new MessageSearch("Python", null, 10, null, null))))
                .extracting(Message::content)
                .containsExactly("kept", "below the threshold");
        assertThat(await(bridge(server).shortTerm().searchMessages(new MessageSearch("Python", null, 10, 0.5, null))))
                .extracting(Message::content)
                .containsExactly("kept");
        verify(postRequestedFor(urlEqualTo("/search_messages"))
                .withRequestBody(equalToJson("{\"query\":\"Python\",\"limit\":10}")));
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void deleteMessagePostsTheMessageAndReadsWhetherItWasDeleted(boolean deleted, WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/delete_message")).willReturn(okJson("{\"deleted\":" + deleted + "}")));

        assertThat(await(bridge(server).shortTerm().deleteMessage(FIRST))).isEqualTo(deleted);

        verify(postRequestedFor(urlEqualTo("/delete_message"))
                .withRequestBody(equalToJson("{\"message_id\":\"%s\"}".formatted(FIRST))));
    }

    @Test
    void clearSessionPostsTheSession(WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/clear_session")).willReturn(noContent()));

        assertThat(await(bridge(server).shortTerm().clearSession(SESSION))).isNull();

        verify(postRequestedFor(urlEqualTo("/clear_session"))
                .withRequestBody(equalToJson("{\"session_id\":\"%s\"}".formatted(SESSION))));
    }

    @Test
    void deleteConversationClearsTheSession(WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/clear_session")).willReturn(noContent()));

        assertThat(await(bridge(server).shortTerm().deleteConversation(SESSION)))
                .isNull();

        verify(postRequestedFor(urlEqualTo("/clear_session"))
                .withRequestBody(equalToJson("{\"session_id\":\"%s\"}".formatted(SESSION))));
    }

    @Test
    void createConversationPostsTheUserAndMetadata(WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/create_conversation")).willReturn(okJson("""
                {"id":"%s","session_id":"%s","messages":[],"title":null,"created_at":"2026-11-09T10:00:00Z",
                 "user_id":"alice","metadata":{"title":"Trip"}}
                """.formatted(UUID.randomUUID(), SESSION))));

        var conversation = await(bridge(server)
                .shortTerm()
                .createConversation(new CreateConversation("alice", Map.of("title", "Trip"))));

        assertThat(conversation.id()).isEqualTo(SESSION);
        assertThat(conversation.userId()).contains("alice");
        assertThat(conversation.title()).contains("Trip");
        verify(postRequestedFor(urlEqualTo("/create_conversation")).withRequestBody(equalToJson("""
                {"user_id":"alice","metadata":{"title":"Trip"}}
                """)));
    }

    @Test
    void getConversationMetadataPostsTheConversation(WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/get_conversation_metadata")).willReturn(okJson("""
                {"id":"%s","created_at":"2026-11-09T10:00:00Z","user_id":"alice","message_count":4}
                """.formatted(SESSION))));

        var conversation = await(bridge(server).shortTerm().getConversationMetadata(SESSION));

        assertThat(conversation.id()).isEqualTo(SESSION);
        assertThat(conversation.userId()).contains("alice");
        assertThat(conversation.messageCount()).contains(4L);
        verify(postRequestedFor(urlEqualTo("/get_conversation_metadata"))
                .withRequestBody(equalToJson("{\"conversation_id\":\"%s\"}".formatted(SESSION))));
    }

    @Test
    void getContextReadsTheThreeTiers(WireMockRuntimeInfo server) {
        var reflection = UUID.randomUUID();
        var observation = UUID.randomUUID();
        stubFor(post(urlEqualTo("/get_context"))
                .willReturn(okJson("""
                {"reflections":[{"id":"%s","conversation_id":"%s","content":"reflected"}],
                 "observations":[{"id":"%s","conversation_id":"%s","content":"observed"}],
                 "recent_messages":[{"id":"%s","role":"user","content":"hello"}]}
                """.formatted(reflection, SESSION, observation, SESSION, FIRST))));

        var context = await(bridge(server).shortTerm().getContext(SESSION));

        assertThat(context.reflections()).containsExactly(new Reflection(reflection, "reflected"));
        assertThat(context.observations()).containsExactly(new Observation(observation, "observed"));
        assertThat(context.recentMessages()).extracting(Message::content).containsExactly("hello");
        verify(postRequestedFor(urlEqualTo("/get_context"))
                .withRequestBody(equalToJson("{\"conversation_id\":\"%s\"}".formatted(SESSION))));
    }

    @Test
    void bulkAddMessagesPostsTheMessagesInOrder(WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/bulk_add_messages")).willReturn(okJson("""
                [{"id":"%s","role":"user","content":"hello","metadata":{"source":"tck"}},
                 {"id":"%s","role":"assistant","content":"hi"}]
                """.formatted(FIRST, SECOND))));

        var added = await(bridge(server)
                .shortTerm()
                .bulkAddMessages(
                        SESSION,
                        List.of(
                                new NewMessage(MessageRole.USER, "hello", Map.of("source", "tck")),
                                NewMessage.assistant("hi"))));

        assertThat(added).extracting(Message::id).containsExactly(FIRST, SECOND);
        verify(postRequestedFor(urlEqualTo("/bulk_add_messages")).withRequestBody(equalToJson("""
                {"conversation_id":"%s","messages":[
                  {"role":"user","content":"hello","metadata":{"source":"tck"}},
                  {"role":"assistant","content":"hi"}]}
                """.formatted(SESSION))));
    }

    @Test
    void getObservationsPostsTheConversationAndLimit(WireMockRuntimeInfo server) {
        var observation = UUID.randomUUID();
        stubFor(post(urlEqualTo("/get_observations")).willReturn(okJson("""
                [{"id":"%s","conversation_id":"%s","content":"observed","created_at":"2026-11-09T10:00:00Z"}]
                """.formatted(observation, SESSION))));

        assertThat(await(bridge(server).shortTerm().getObservations(SESSION, 5)))
                .containsExactly(new Observation(observation, "observed"));
        assertThat(await(bridge(server).shortTerm().getObservations(SESSION))).hasSize(1);
        verify(postRequestedFor(urlEqualTo("/get_observations"))
                .withRequestBody(equalToJson("{\"conversation_id\":\"%s\",\"limit\":5}".formatted(SESSION))));
        verify(postRequestedFor(urlEqualTo("/get_observations"))
                .withRequestBody(equalToJson("{\"conversation_id\":\"%s\"}".formatted(SESSION))));
    }

    @Test
    void getReflectionsPostsTheConversation(WireMockRuntimeInfo server) {
        var reflection = UUID.randomUUID();
        stubFor(post(urlEqualTo("/get_reflections")).willReturn(okJson("""
                [{"id":"%s","conversation_id":"%s","content":"reflected"}]
                """.formatted(reflection, SESSION))));

        assertThat(await(bridge(server).shortTerm().getReflections(SESSION)))
                .containsExactly(new Reflection(reflection, "reflected"));
        verify(postRequestedFor(urlEqualTo("/get_reflections"))
                .withRequestBody(equalToJson("{\"conversation_id\":\"%s\"}".formatted(SESSION))));
    }

    @Test
    void aMessageMetadataValueThatIsNotAStringIsReadAsItsJsonText(WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/search_messages")).willReturn(okJson("""
                [{"id":"%s","role":"user","content":"I love Python",
                  "metadata":{"source":"tck","similarity":0.899,"active":true,"nested":{"a":1}}}]
                """.formatted(FIRST))));

        assertThat(await(bridge(server).shortTerm().searchMessages(new MessageSearch("Python", null, 10, null, null))))
                .singleElement()
                .extracting(Message::metadata)
                .isEqualTo(Map.of("source", "tck", "similarity", "0.899", "active", "true", "nested", "{\"a\":1}"));
    }

    @Test
    void aConversationMetadataValueThatIsNotAStringIsReadAsItsJsonText(WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/list_conversations")).willReturn(okJson("""
                [{"session_id":"%s","metadata":{"source":"tck","count":42},
                  "messages":[{"id":"%s","role":"user","content":"hi","metadata":{"num":99}}]}]
                """.formatted(SESSION, FIRST))));
        stubFor(post(urlEqualTo("/get_conversation")).willReturn(okJson("""
                {"messages":[{"id":"%s","role":"user","content":"hi","metadata":{"num":99}}]}
                """.formatted(FIRST))));

        assertThat(await(bridge(server).shortTerm().listConversations(new ListConversations(25, null)))
                        .conversations())
                .singleElement()
                .extracting(Conversation::metadata)
                .isEqualTo(Map.of("source", "tck", "count", "42"));
        assertThat(await(bridge(server).shortTerm().getConversation(SESSION)).messages())
                .singleElement()
                .extracting(Message::metadata)
                .isEqualTo(Map.of("num", "99"));
    }

    static MemoryClient bridge(WireMockRuntimeInfo server) {
        return MemoryClient.create(MemoryClientConfiguration.builder()
                .baseUrl(server.getHttpBaseUrl())
                .build());
    }
}
