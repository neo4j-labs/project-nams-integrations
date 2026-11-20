package com.neo4jlabs.nams.http;

import static com.github.tomakehurst.wiremock.client.WireMock.delete;
import static com.github.tomakehurst.wiremock.client.WireMock.deleteRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getAllServeEvents;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.stubFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.verify;
import static com.neo4jlabs.nams.testsupport.TestAwaitSupport.await;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import com.neo4jlabs.nams.MemoryClient;
import com.neo4jlabs.nams.MemoryClientConfiguration;
import com.neo4jlabs.nams.conversation.Conversation;
import com.neo4jlabs.nams.conversation.ListConversations;
import com.neo4jlabs.nams.conversation.Message;
import com.neo4jlabs.nams.conversation.MessageSearch;
import com.neo4jlabs.nams.conversation.NewMessage;
import com.neo4jlabs.nams.conversation.Observation;
import com.neo4jlabs.nams.conversation.Reflection;
import com.neo4jlabs.nams.conversation.SessionInfo;
import java.time.Instant;
import java.util.Collections;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junitpioneer.jupiter.ClearEnvironmentVariable;

/** Short-term memory over REST: the route, query, and body of each operation, and its response mapping. */
@WireMockTest
@ClearEnvironmentVariable(key = "MEMORY_API_KEY")
@ClearEnvironmentVariable(key = "MEMORY_ENDPOINT")
class RestShortTermMemoryTest {
    private static final UUID CONVERSATION = UUID.fromString("a2f55d70-838f-4c41-ae7d-dad30fd25720");
    private static final UUID FIRST = UUID.fromString("3b3af5b6-2bff-41fc-bdb2-c72e63822d47");
    private static final UUID SECOND = UUID.fromString("0e8b6c63-1b9a-4b55-9c1e-6a0f41d2f6aa");

    @Test
    void getConversationReadsTheNewestMessagesOldestFirst(WireMockRuntimeInfo server) {
        stubFor(get(urlEqualTo("/v1/conversations/" + CONVERSATION + "/messages?limit=2"))
                .willReturn(okJson("""
                {"messages":[
                  {"id":"%s","role":"assistant","content":"second","createdAt":"2026-11-09T10:00:01Z"},
                  {"id":"%s","role":"user","content":"first","createdAt":"2026-11-09T10:00:00Z"}]}
                """.formatted(SECOND, FIRST))));

        var history = await(rest(server).shortTerm().getConversation(CONVERSATION, 2));

        assertThat(history.messages()).extracting(Message::id).containsExactly(FIRST, SECOND);
        assertThat(history.conversation().id()).isEqualTo(CONVERSATION);
        assertThat(history.conversation().createdAt()).isEmpty();
    }

    @Test
    void getConversationWithoutALimitLeavesTheLimitToTheService(WireMockRuntimeInfo server) {
        stubFor(get(urlEqualTo("/v1/conversations/" + CONVERSATION + "/messages"))
                .willReturn(okJson("{\"messages\":[]}")));

        assertThat(await(rest(server).shortTerm().getConversation(CONVERSATION)).messages())
                .isEmpty();
    }

    @Test
    void listSessionsReadsConversationsAsSessions(WireMockRuntimeInfo server) {
        stubFor(get(urlEqualTo("/v1/conversations?limit=100")).willReturn(okJson("""
                {"conversations":[{"id":"%s","messageCount":3,"createdAt":"2026-11-09T10:00:00Z"},
                                  {"id":"%s"}],"next_cursor":""}
                """.formatted(FIRST, SECOND))));

        var sessions = await(rest(server).shortTerm().listSessions());

        assertThat(sessions)
                .containsExactly(
                        new SessionInfo(FIRST, 3, Instant.parse("2026-11-09T10:00:00Z"), null),
                        new SessionInfo(SECOND, 0, null, null));
    }

    @Test
    void listSessionsReadsOnePage(WireMockRuntimeInfo server) {
        stubFor(get(urlEqualTo("/v1/conversations?limit=3")).willReturn(okJson("""
                {"conversations":[{"id":"%s"},{"id":"%s"}],"next_cursor":"page-2"}
                """.formatted(FIRST, SECOND))));

        var sessions = await(rest(server).shortTerm().listSessions(3));

        assertThat(sessions).extracting(SessionInfo::sessionId).containsExactly(FIRST, SECOND);
        verify(1, getRequestedFor(urlPathEqualTo("/v1/conversations")));
    }

    @Test
    void listConversationsReadsOnePageForOneUser(WireMockRuntimeInfo server) {
        stubFor(get(urlEqualTo("/v1/conversations?limit=3&userId=alice")).willReturn(okJson("""
                {"conversations":[{"id":"%s","userId":"alice"}],"next_cursor":"page-2"}
                """.formatted(FIRST))));

        var page = await(rest(server).shortTerm().listConversations(new ListConversations(3, "alice")));

        assertThat(page.conversations()).extracting(Conversation::id).containsExactly(FIRST);
        assertThat(page.getNextCursor()).contains("page-2");
        verify(1, getRequestedFor(urlPathEqualTo("/v1/conversations")));
    }

    @Test
    void searchMessagesSearchesTheConversationAndKeepsScoresAtTheThreshold(WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/v1/conversations/" + CONVERSATION + "/search"))
                .willReturn(okJson("""
                {"messages":[{"id":"%s","role":"user","content":"kept","score":0.5},
                             {"id":"%s","role":"user","content":"dropped","score":0.49}],"searchType":"vector"}
                """.formatted(FIRST, SECOND))));

        var found =
                await(rest(server).shortTerm().searchMessages(new MessageSearch("Python", CONVERSATION, 5, 0.5, null)));

        assertThat(found).extracting(Message::content).containsExactly("kept");
        verify(postRequestedFor(urlEqualTo("/v1/conversations/" + CONVERSATION + "/search"))
                .withRequestBody(equalToJson("{\"query\":\"Python\",\"limit\":5}")));
    }

    @Test
    void searchMessagesWithoutASessionSearchesEveryConversationAndKeepsScoresAtTheThreshold(
            WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/v1/messages/search")).willReturn(okJson("""
                {"messages":[{"id":"%s","role":"user","content":"kept","score":0.7},
                             {"id":"%s","role":"user","content":"dropped","score":0.69}],"searchType":"vector"}
                """.formatted(FIRST, SECOND))));

        var found = await(rest(server).shortTerm().searchMessages(new MessageSearch("Python", null, 5, 0.7, null)));

        assertThat(found).extracting(Message::content).containsExactly("kept");
        verify(postRequestedFor(urlEqualTo("/v1/messages/search"))
                .withRequestBody(equalToJson("{\"query\":\"Python\",\"limit\":5}")));
    }

    @Test
    void clearSessionDeletesTheConversation(WireMockRuntimeInfo server) {
        stubFor(delete(urlEqualTo("/v1/conversations/" + CONVERSATION)).willReturn(okJson("{\"status\":\"deleted\"}")));

        assertThat(await(rest(server).shortTerm().clearSession(CONVERSATION))).isNull();

        verify(deleteRequestedFor(urlEqualTo("/v1/conversations/" + CONVERSATION)));
    }

    @Test
    void getObservationsReadsTheConversationsObservations(WireMockRuntimeInfo server) {
        stubFor(get(urlEqualTo("/v1/conversations/" + CONVERSATION + "/observations?limit=5"))
                .willReturn(okJson("""
                {"observations":[{"id":"%s","conversationId":"%s","content":"observed","sourceMsgIds":[]}]}
                """.formatted(FIRST, CONVERSATION))));
        stubFor(get(urlEqualTo("/v1/conversations/" + CONVERSATION + "/observations"))
                .willReturn(okJson("{\"observations\":[]}")));

        assertThat(await(rest(server).shortTerm().getObservations(CONVERSATION, 5)))
                .containsExactly(new Observation(FIRST, "observed"));
        assertThat(await(rest(server).shortTerm().getObservations(CONVERSATION)))
                .isEmpty();
    }

    @Test
    void getReflectionsReadsTheConversationsReflections(WireMockRuntimeInfo server) {
        stubFor(get(urlEqualTo("/v1/conversations/" + CONVERSATION + "/reflections"))
                .willReturn(okJson("""
                {"reflections":[{"id":"%s","conversationId":"%s","content":"reflected"}]}
                """.formatted(FIRST, CONVERSATION))));

        assertThat(await(rest(server).shortTerm().getReflections(CONVERSATION)))
                .containsExactly(new Reflection(FIRST, "reflected"));
    }

    @Test
    void bulkAddMessagesTakesAtMostAHundredMessages(WireMockRuntimeInfo server) {
        var messages = Collections.nCopies(101, NewMessage.user("hello"));

        assertThatThrownBy(() -> rest(server).shortTerm().bulkAddMessages(CONVERSATION, messages))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("bulkAddMessages accepts at most 100 messages");
        assertThatThrownBy(() ->
                        BridgeShortTermMemoryTest.bridge(server).shortTerm().bulkAddMessages(CONVERSATION, messages))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(getAllServeEvents()).isEmpty();
    }

    static MemoryClient rest(WireMockRuntimeInfo server) {
        return MemoryClient.create(MemoryClientConfiguration.builder()
                .baseUrl(server.getHttpBaseUrl() + "/v1")
                .apiKey("nams_unit-test-key")
                .build());
    }
}
