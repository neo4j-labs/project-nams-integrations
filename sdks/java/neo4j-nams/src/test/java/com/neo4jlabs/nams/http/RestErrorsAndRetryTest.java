package com.neo4jlabs.nams.http;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.findAll;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.request;
import static com.github.tomakehurst.wiremock.client.WireMock.stubFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.neo4jlabs.nams.testsupport.TestAwaitSupport.await;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder;
import com.github.tomakehurst.wiremock.http.Fault;
import com.github.tomakehurst.wiremock.http.RequestMethod;
import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import com.github.tomakehurst.wiremock.matching.RequestPatternBuilder;
import com.github.tomakehurst.wiremock.stubbing.Scenario;
import com.neo4jlabs.nams.MemoryClient;
import com.neo4jlabs.nams.MemoryClientConfiguration;
import com.neo4jlabs.nams.conversation.ListConversations;
import com.neo4jlabs.nams.conversation.NewMessage;
import com.neo4jlabs.nams.entity.NewEntity;
import com.neo4jlabs.nams.exception.AuthenticationException;
import com.neo4jlabs.nams.exception.BadRequestException;
import com.neo4jlabs.nams.exception.ConflictException;
import com.neo4jlabs.nams.exception.ForbiddenException;
import com.neo4jlabs.nams.exception.InvalidLimitException;
import com.neo4jlabs.nams.exception.MemoryClientException;
import com.neo4jlabs.nams.exception.MemoryServiceException;
import com.neo4jlabs.nams.exception.RateLimitException;
import com.neo4jlabs.nams.exception.ServiceUnavailableException;
import com.neo4jlabs.nams.exception.UnprocessableEntityException;
import com.neo4jlabs.nams.http.internal.HttpTransports;
import com.neo4jlabs.nams.testsupport.OpenApiContract;
import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.UnaryOperator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.junitpioneer.jupiter.ClearEnvironmentVariable;

/** REST failures as typed exceptions, and when the client sends a request again. */
@WireMockTest
@ClearEnvironmentVariable(key = "MEMORY_API_KEY")
@ClearEnvironmentVariable(key = "MEMORY_ENDPOINT")
class RestErrorsAndRetryTest {
    private static final String CONVERSATIONS = "/v1/conversations?limit=20";

    @Test
    void a403IsAForbiddenExceptionThatIsStillAnAuthenticationException(WireMockRuntimeInfo server) {
        stubFor(get(urlEqualTo(CONVERSATIONS)).willReturn(json(403, "{\"error\":\"not a member of workspace\"}")));

        var failure = catchThrowable(() -> await(listConversations(client(server))));

        assertThat(failure)
                .isInstanceOf(ForbiddenException.class)
                .isInstanceOf(AuthenticationException.class)
                .isInstanceOf(MemoryServiceException.class);
    }

    @Test
    void connectFailsWithAForbiddenExceptionOnA403(WireMockRuntimeInfo server) {
        stubFor(get(urlEqualTo("/v1/conversations?limit=1"))
                .willReturn(json(403, "{\"error\":\"not a member of workspace\"}")));

        var failure = catchThrowable(() -> await(client(server).connect()));

        assertThat(failure).isInstanceOf(ForbiddenException.class);
    }

    @Test
    void a401IsAnAuthenticationExceptionButNotForbidden(WireMockRuntimeInfo server) {
        stubFor(get(urlEqualTo(CONVERSATIONS)).willReturn(json(401, "{\"error\":\"invalid api key\"}")));

        var failure = catchThrowable(() -> await(listConversations(client(server))));

        assertThat(failure).isInstanceOf(AuthenticationException.class).isNotInstanceOf(ForbiddenException.class);
    }

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {
                "400 | {\"error\":\"bad_request\",\"message\":\"limit must be a number\"} | BadRequestException",
                "409 | {\"error\":\"database_unavailable\",\"message\":\"workspace database is unavailable\"} | ConflictException",
                "422 | {\"error\":\"cross_user_merge\",\"message\":\"entities belong to different users\"} | UnprocessableEntityException",
                "424 | {\"error\":\"external_database_error\",\"message\":\"the workspace database refused the connection\"} | ExternalDatabaseException",
                "429 | {\"error\":\"rate_limited\",\"message\":\"too many requests\"} | RateLimitException",
                "503 | {\"error\":\"user_partition_not_ready\",\"message\":\"partition is not ready\",\"workspaceId\":\"ws-1\"} | ServiceUnavailableException",
                "404 | {\"error\":\"conversation not found\"} | MemoryServiceException",
                "500 | {\"error\":\"internal\",\"message\":\"unexpected failure\"} | MemoryServiceException"
            })
    void eachStatusFailsWithItsOwnType(int status, String body, String type, WireMockRuntimeInfo server) {
        stubFor(get(urlEqualTo(CONVERSATIONS)).willReturn(json(status, body)));

        var failure = catchThrowable(() -> await(listConversations(client(server))));

        assertThat(failure).isInstanceOf(MemoryServiceException.class);
        assertThat(failure.getClass().getSimpleName()).isEqualTo(type);
        assertThat(((MemoryServiceException) failure).statusCode()).isEqualTo(status);
    }

    @Test
    void theBridgeKeepsAPlainServiceExceptionForA403(WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/list_conversations")).willReturn(json(403, "{\"error\":\"forbidden\"}")));
        var bridge = MemoryClient.create(MemoryClientConfiguration.builder()
                .baseUrl(server.getHttpBaseUrl())
                .build());

        var failure = catchThrowable(() -> await(listConversations(bridge)));

        assertThat(failure.getClass()).isEqualTo(MemoryServiceException.class);
        assertThat(failure).hasMessage("listConversations failed with HTTP 403");
    }

    @Test
    void aTypeTheActiveOntologyDoesNotDeclareIsASchemaViolation(WireMockRuntimeInfo server) {
        var body = "{\"error\":\"schema_violation\",\"message\":\"Type Spaceship is not declared\","
                + "\"declared_types\":[\"Person\",\"Hotel\"]}";
        stubFor(post(urlEqualTo("/v1/entities")).willReturn(json(422, body)));

        var failure = catchThrowable(
                () -> await(client(server).longTerm().addEntity(new NewEntity("Enterprise", "Spaceship", null, null))));

        assertThat(failure).isInstanceOfSatisfying(UnprocessableEntityException.class, unprocessable -> {
            assertThat(unprocessable.statusCode()).isEqualTo(422);
            assertThat(unprocessable.code()).isEqualTo(Optional.of("schema_violation"));
            assertThat(unprocessable.responseBodyExcerpt()).isEqualTo(body);
        });
    }

    @Test
    void aServiceExceptionCarriesTheServicesCode(WireMockRuntimeInfo server) {
        stubFor(get(urlEqualTo(CONVERSATIONS))
                .willReturn(json(
                        409,
                        "{\"error\":\"database_unavailable\",\"message\":\"workspace database is unavailable\"}")));

        var failure = (MemoryServiceException) catchThrowable(() -> await(listConversations(client(server))));

        assertThat(failure.code()).isEqualTo(Optional.of("database_unavailable"));
    }

    @Test
    void aCodeFieldIsTheCodeWhenErrorIsFreeText(WireMockRuntimeInfo server) {
        stubFor(get(urlEqualTo(CONVERSATIONS))
                .willReturn(json(409, "{\"code\":\"database_busy\",\"error\":\"the workspace database is busy\"}")));

        var failure = (MemoryServiceException) catchThrowable(() -> await(listConversations(client(server))));

        assertThat(failure.code()).isEqualTo(Optional.of("database_busy"));
    }

    @Test
    void invalidLimitCarriesTheMostTheServiceReturns(WireMockRuntimeInfo server) {
        stubFor(get(urlEqualTo("/v1/conversations?limit=500"))
                .willReturn(json(
                        400, "{\"error\":\"invalid_limit\",\"message\":\"limit must be at most 100\",\"max\":100}")));

        var failure = catchThrowable(
                () -> await(client(server).shortTerm().listConversations(new ListConversations(500, null))));

        assertThat(failure).isInstanceOf(InvalidLimitException.class).isInstanceOf(BadRequestException.class);
        assertThat(((InvalidLimitException) failure).max()).isEqualTo(OptionalInt.of(100));
    }

    @Test
    void retryAfterIsReadInSeconds(WireMockRuntimeInfo server) {
        stubFor(get(urlEqualTo(CONVERSATIONS))
                .willReturn(json(429, "{\"error\":\"rate_limited\",\"message\":\"too many requests\"}")
                        .withHeader("Retry-After", "3600")));

        var failure = catchThrowable(() -> await(listConversations(client(server))));

        assertThat(failure).isInstanceOf(RateLimitException.class);
        assertThat(((MemoryServiceException) failure).retryAfter()).isEqualTo(Optional.of(Duration.ofHours(1)));
    }

    private static final UUID CONVERSATION = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final String MESSAGES = "/v1/conversations/" + CONVERSATION + "/messages";

    /** Answers successive {@code method} requests to {@code url} with {@code replies}, in order. */
    private static void replies(String method, String url, ResponseDefinitionBuilder... replies) {
        for (int i = 0; i < replies.length; i++) {
            stubFor(request(method, urlEqualTo(url))
                    .inScenario("replies")
                    .whenScenarioStateIs(i == 0 ? Scenario.STARTED : "reply-" + i)
                    .willReturn(replies[i])
                    .willSetStateTo("reply-" + (i + 1)));
        }
    }

    private static ResponseDefinitionBuilder refusal(int status, String code, String retryAfter) {
        var reply = json(status, "{\"error\":\"" + code + "\",\"message\":\"refused: " + code + "\"}");
        return retryAfter == null ? reply : reply.withHeader("Retry-After", retryAfter);
    }

    private static ResponseDefinitionBuilder messageCreated() {
        return OpenApiContract.response("post", "/v1/conversations/{id}/messages");
    }

    private static java.util.concurrent.CompletableFuture<?> addMessage(MemoryClient client) {
        return client.shortTerm().addMessage(CONVERSATION, NewMessage.user("Find hotels in Zermatt"));
    }

    private static final UUID ENTITY = UUID.fromString("44444444-4444-4444-4444-444444444444");
    private static final UUID OTHER = UUID.fromString("55555555-5555-5555-5555-555555555555");
    private static final String FEEDBACK = "/v1/entities/" + ENTITY + "/feedback";

    private static ResponseDefinitionBuilder feedbackStored() {
        return OpenApiContract.response("put", "/v1/entities/{id}/feedback");
    }

    private static java.util.concurrent.CompletableFuture<?> setEntityFeedback(MemoryClient client) {
        return client.longTerm().setEntityFeedback(ENTITY, 0.75, true);
    }

    private static int requests(String method, String url) {
        return findAll(RequestPatternBuilder.newRequestPattern(RequestMethod.fromString(method), urlEqualTo(url)))
                .size();
    }

    @Test
    void aPostIsSentAgainAfterARefusalMadeBeforeActing(WireMockRuntimeInfo server) {
        replies("POST", MESSAGES, refusal(503, "writes_paused", "0"), messageCreated());

        assertThat(await(addMessage(client(server)))).isNotNull();

        assertThat(requests("POST", MESSAGES)).isEqualTo(2);
    }

    @Test
    void aPutIsSentAgainAfterARefusalMadeBeforeActing(WireMockRuntimeInfo server) {
        replies("PUT", FEEDBACK, refusal(409, "database_busy", "0"), feedbackStored());

        assertThat(await(setEntityFeedback(client(server)))).isNotNull();

        assertThat(requests("PUT", FEEDBACK)).isEqualTo(2);
    }

    @Test
    void theClientGivesUpAfterTwoRetriesByDefault(WireMockRuntimeInfo server) {
        var busy = refusal(409, "database_busy", "0");
        replies("POST", MESSAGES, busy, busy, busy, messageCreated());

        var failure = catchThrowable(() -> await(addMessage(client(server))));

        assertThat(failure).isInstanceOf(ConflictException.class);
        assertThat(requests("POST", MESSAGES)).isEqualTo(3);
    }

    @Test
    void aRetryAfterLongerThan120SecondsFailsAtOnce(WireMockRuntimeInfo server) {
        replies("POST", MESSAGES, refusal(503, "writes_paused", "121"), messageCreated());

        var failure = catchThrowable(() -> MemoryClient.await(addMessage(client(server)), Duration.ofSeconds(2)));

        assertThat(failure).isInstanceOf(ServiceUnavailableException.class);
        assertThat(((MemoryServiceException) failure).retryAfter()).isEqualTo(Optional.of(Duration.ofSeconds(121)));
        assertThat(requests("POST", MESSAGES)).isEqualTo(1);
    }

    @Test
    void aPostIsSentAgainAfterA429RateLimitedWithRetryAfter(WireMockRuntimeInfo server) {
        replies("POST", MESSAGES, refusal(429, "rate_limited", "0"), messageCreated());

        await(addMessage(client(server)));

        assertThat(requests("POST", MESSAGES)).isEqualTo(2);
    }

    private static final String CONVERSATION_URL = "/v1/conversations/" + CONVERSATION;

    private static java.util.concurrent.CompletableFuture<?> call(MemoryClient client, String verb) {
        return switch (verb) {
            case "GET" -> listConversations(client);
            case "DELETE" -> client.shortTerm().deleteConversation(CONVERSATION);
            case "PUT" -> setEntityFeedback(client);
            default -> addMessage(client);
        };
    }

    private static String url(String verb) {
        return switch (verb) {
            case "GET" -> CONVERSATIONS;
            case "DELETE" -> CONVERSATION_URL;
            case "PUT" -> FEEDBACK;
            default -> MESSAGES;
        };
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(
            delimiter = '|',
            nullValues = "-",
            value = {
                "a listed code without Retry-After | 409 | database_busy | - | POST",
                "Retry-After on an unlisted code | 503 | db_unreachable | 0 | POST",
                "a 429 with another code and Retry-After | 429 | too_many_attempts | 0 | POST",
                "a 429 without Retry-After | 429 | too_many_attempts | - | POST",
                "Retry-After as an HTTP date | 503 | writes_paused | Wed, 21 Oct 2026 07:28:00 GMT | POST",
                "a 502 on a GET | 502 | bad_gateway | - | GET",
                "a 503 with an unlisted code and Retry-After on a DELETE | 503 | db_unreachable | 0 | DELETE",
                "a listed code without Retry-After on a PUT | 409 | database_busy | - | PUT",
                "a 502 on a PUT | 502 | bad_gateway | - | PUT",
                "a 502 on a POST | 502 | bad_gateway | - | POST"
            })
    void aRequestIsNotSentAgainOutsideTheRule(
            String because, int status, String code, String retryAfter, String verb, WireMockRuntimeInfo server) {
        replies(verb, url(verb), refusal(status, code, retryAfter), messageCreated());

        var failure = catchThrowable(() -> await(call(client(server), verb)));

        assertThat(failure).isInstanceOf(MemoryServiceException.class);
        assertThat(requests(verb, url(verb))).as(because).isEqualTo(1);
    }

    @Test
    void aGetIsSentAgainAfterItsConnectionIsReset(WireMockRuntimeInfo server) {
        replies(
                "GET",
                CONVERSATIONS,
                aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER),
                okJson("{\"conversations\":[]}"));
        var started = System.nanoTime();

        assertThat(await(listConversations(client(server))).conversations()).isEmpty();

        assertThat(Duration.ofNanos(System.nanoTime() - started)).isGreaterThanOrEqualTo(Duration.ofMillis(450));
    }

    @ParameterizedTest
    @ValueSource(strings = {"DELETE", "PUT"})
    void aDeleteOrPutIsSentAgainAfterItsConnectionIsReset(String verb, WireMockRuntimeInfo server) {
        replies(
                verb,
                url(verb),
                aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER),
                verb.equals("PUT") ? feedbackStored() : aResponse().withStatus(204));

        await(call(client(server), verb));

        assertThat(requests(verb, url(verb))).isGreaterThanOrEqualTo(2);
    }

    @Test
    void aPostIsNotSentAgainAfterItsConnectionIsReset(WireMockRuntimeInfo server) {
        replies("POST", MESSAGES, aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER), messageCreated());

        var failure = catchThrowable(() -> await(addMessage(client(server))));

        assertThat(failure).isExactlyInstanceOf(MemoryClientException.class);
        assertThat(requests("POST", MESSAGES)).isEqualTo(1);
    }

    /** A transport that fails the first exchange with {@code failure}, then sends through the JDK client. */
    private static HttpTransport failingOnce(Exception failure, AtomicInteger calls) {
        var delegate = HttpTransports.select(HttpClient.newHttpClient());
        return new HttpTransport() {
            @Override
            public String name() {
                return "failing-once";
            }

            @Override
            public java.util.concurrent.CompletableFuture<HttpResult> send(HttpCall call) {
                return calls.getAndIncrement() == 0
                        ? java.util.concurrent.CompletableFuture.failedFuture(failure)
                        : delegate.send(call);
            }
        };
    }

    @Test
    void aGetIsSentAgainAfterItTimesOutOrFailsWithAnIoError(WireMockRuntimeInfo server) {
        stubFor(get(urlEqualTo(CONVERSATIONS)).willReturn(okJson("{\"conversations\":[]}")));
        for (var failure : new Exception[] {
            new HttpTimeoutException("request timed out"),
            new IOException("connection reset"),
            new TimeoutException("timed out")
        }) {
            var calls = new AtomicInteger();
            var client = client(server, builder -> builder.httpTransport(failingOnce(failure, calls)));

            assertThat(await(listConversations(client)).conversations())
                    .as(failure.toString())
                    .isEmpty();
            assertThat(calls).as(failure.toString()).hasValue(2);
        }
    }

    @Test
    void aGetIsNotSentAgainAfterAFailureThatIsNotAnIoErrorOrTimeout(WireMockRuntimeInfo server) {
        stubFor(get(urlEqualTo(CONVERSATIONS)).willReturn(okJson("{\"conversations\":[]}")));
        var calls = new AtomicInteger();
        var client = client(
                server,
                builder -> builder.httpTransport(
                        failingOnce(new RejectedExecutionException("executor is shut down"), calls)));

        var failure = catchThrowable(() -> await(listConversations(client)));

        assertThat(failure)
                .isExactlyInstanceOf(MemoryClientException.class)
                .hasCauseInstanceOf(RejectedExecutionException.class);
        assertThat(calls).hasValue(1);
    }

    @Test
    void aFailureWhileDecidingToRetryFailsTheOperationInsteadOfLeavingItPending(WireMockRuntimeInfo server) {
        var transport = new HttpTransport() {
            @Override
            public String name() {
                return "unreadable-cause";
            }

            @Override
            public java.util.concurrent.CompletableFuture<HttpResult> send(HttpCall call) {
                return java.util.concurrent.CompletableFuture.failedFuture(new UnreadableCause());
            }
        };
        var client = client(server, builder -> builder.httpTransport(transport));

        var failure = catchThrowable(() -> await(listConversations(client)));

        assertThat(failure).isInstanceOf(IllegalStateException.class).hasMessage("cause lookup failed");
    }

    private static final class UnreadableCause extends IllegalStateException {
        private static final long serialVersionUID = 1L;

        @Override
        public synchronized Throwable getCause() {
            throw new IllegalStateException("cause lookup failed");
        }
    }

    @Test
    void aRequestIsSentOnceWithMaxRetriesZero(WireMockRuntimeInfo server) {
        replies("POST", MESSAGES, refusal(503, "writes_paused", "0"), messageCreated());

        var failure = catchThrowable(() -> await(addMessage(client(server, builder -> builder.maxRetries(0)))));

        assertThat(failure).isInstanceOf(ServiceUnavailableException.class);
        assertThat(requests("POST", MESSAGES)).isEqualTo(1);
    }

    @Test
    void aRetryAfterLongerThanMaxRetryWaitFailsAtOnce(WireMockRuntimeInfo server) {
        replies("POST", MESSAGES, refusal(409, "database_busy", "6"), messageCreated());
        var client = client(server, builder -> builder.maxRetryWait(Duration.ofSeconds(5)));

        var failure = catchThrowable(() -> MemoryClient.await(addMessage(client), Duration.ofSeconds(2)));

        assertThat(failure).isInstanceOf(ConflictException.class);
        assertThat(requests("POST", MESSAGES)).isEqualTo(1);
    }

    @Test
    void theRetrySettingsRejectANegativeCountAndANullOrNegativeWait() {
        var builder = MemoryClientConfiguration.builder();

        assertThat(catchThrowable(() -> builder.maxRetries(-1))).isInstanceOf(IllegalArgumentException.class);
        assertThat(catchThrowable(() -> builder.maxRetryWait(null))).isInstanceOf(NullPointerException.class);
        assertThat(catchThrowable(() -> builder.maxRetryWait(Duration.ofSeconds(-1))))
                .isInstanceOf(IllegalArgumentException.class);
    }

    /** Waits until {@code count} requests have arrived, for at most two seconds. */
    private static void awaitRequests(String method, String url, int count) throws InterruptedException {
        for (int i = 0; i < 200 && requests(method, url) < count; i++) {
            Thread.sleep(10);
        }
        assertThat(requests(method, url)).isEqualTo(count);
    }

    @Test
    void cancellingTheFutureStopsTheWaitBeforeARetry(WireMockRuntimeInfo server) throws Exception {
        replies("POST", MESSAGES, refusal(503, "writes_paused", "1"), messageCreated());
        var future = addMessage(client(server));
        awaitRequests("POST", MESSAGES, 1);

        future.cancel(true);
        Thread.sleep(1500);

        assertThat(requests("POST", MESSAGES)).isEqualTo(1);
    }

    @ParameterizedTest
    @ValueSource(strings = {"listConversations", "listSessions"})
    void cancellingAListStopsTheWaitBeforeARetry(String operation, WireMockRuntimeInfo server) throws Exception {
        var url = operation.equals("listSessions") ? "/v1/conversations?limit=100" : CONVERSATIONS;
        replies("GET", url, refusal(503, "writes_paused", "1"), okJson("{\"conversations\":[]}"));
        var client = client(server);
        var future = operation.equals("listSessions") ? client.shortTerm().listSessions() : listConversations(client);
        awaitRequests("GET", url, 1);

        future.cancel(true);
        Thread.sleep(1500);

        assertThat(requests("GET", url)).isEqualTo(1);
    }

    @Test
    void cancellingAddEntityStopsTheWaitBeforeARetry(WireMockRuntimeInfo server) throws Exception {
        replies(
                "POST",
                "/v1/entities",
                refusal(409, "database_busy", "1"),
                OpenApiContract.response("post", "/v1/entities"));
        var future = client(server).longTerm().addEntity(new NewEntity("Alice", "person", null, null));
        awaitRequests("POST", "/v1/entities", 1);

        future.cancel(true);
        Thread.sleep(1500);

        assertThat(requests("POST", "/v1/entities")).isEqualTo(1);
    }

    @Test
    void cancellingAddEntityStopsTheWaitBeforeReadingTheMergedEntityAgain(WireMockRuntimeInfo server) throws Exception {
        var created = UUID.fromString("22222222-2222-2222-2222-222222222222");
        var merged = UUID.fromString("33333333-3333-3333-3333-333333333333");
        stubFor(post(urlEqualTo("/v1/entities"))
                .willReturn(json(
                        200,
                        "{\"id\":\"" + created + "\",\"resolution\":\"merged\",\"merged_into\":\"" + merged + "\"}")));
        replies(
                "GET",
                "/v1/entities/" + merged,
                refusal(503, "writes_paused", "1"),
                OpenApiContract.response("get", "/v1/entities/{id}"));
        var future = client(server).longTerm().addEntity(new NewEntity("Alice", "person", null, null));
        awaitRequests("GET", "/v1/entities/" + merged, 1);

        future.cancel(true);
        Thread.sleep(1500);

        assertThat(requests("GET", "/v1/entities/" + merged)).isEqualTo(1);
    }

    @Test
    void cancellingClearAllDataStopsTheWaitBeforeTheNextCall(WireMockRuntimeInfo server) throws Exception {
        replies(
                "DELETE",
                "/v1/memory/all",
                okJson("{\"status\":\"incomplete\"}"),
                refusal(503, "writes_paused", "1"),
                okJson("{\"status\":\"deleted\"}"));
        var future = client(server).clearAllData();
        awaitRequests("DELETE", "/v1/memory/all", 2);

        future.cancel(true);
        Thread.sleep(1500);

        assertThat(requests("DELETE", "/v1/memory/all")).isEqualTo(2);
    }

    @Test
    void cancellingMergeDuplicateEntitiesStopsTheWaitBeforeNamingTheEntity(WireMockRuntimeInfo server)
            throws Exception {
        var entityUrl = "/v1/entities/" + ENTITY;
        stubFor(post(urlEqualTo("/v1/entities/" + OTHER + "/merge"))
                .willReturn(okJson("""
                        {"status":"merged","sourceId":"%s","targetId":"%s","entity":{"id":"%s","name":"Alice"}}
                        """.formatted(OTHER, ENTITY, ENTITY))));
        replies(
                "PUT",
                entityUrl,
                refusal(503, "writes_paused", "1"),
                OpenApiContract.response("put", "/v1/entities/{id}"));
        var future = client(server).longTerm().mergeDuplicateEntities(OTHER, ENTITY, "Alice Smith");
        awaitRequests("PUT", entityUrl, 1);

        future.cancel(true);
        Thread.sleep(1500);

        assertThat(requests("PUT", entityUrl)).isEqualTo(1);
    }

    @Test
    void theMessageGivesTheOperationStatusCodeAndText(WireMockRuntimeInfo server) {
        stubFor(get(urlEqualTo(CONVERSATIONS))
                .willReturn(json(
                        409,
                        "{\"error\":\"database_unavailable\",\"message\":\"workspace database is unavailable\"}")));

        var failure = catchThrowable(() -> await(listConversations(client(server))));

        assertThat(failure)
                .hasMessage(
                        "listConversations failed: HTTP 409: database_unavailable: workspace database is unavailable");
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', textBlock = """
            a 403 names its text      | 403 | {"error":"not a member of workspace"}              | listConversations failed: HTTP 403: not a member of workspace
            a 401 names code and text | 401 | {"error":"unauthorized","message":"invalid API key"} | listConversations failed: HTTP 401: unauthorized: invalid API key
            a 404 names its text      | 404 | {"error":"conversation not found"}                  | listConversations failed: HTTP 404: conversation not found
            a bare 500 names nothing  | 500 | upstream broke                                      | listConversations failed: HTTP 500
            """)
    void everyRestFailureNamesTheOperationAndStatus(
            String because, int status, String body, String message, WireMockRuntimeInfo server) {
        stubFor(get(urlEqualTo(CONVERSATIONS)).willReturn(json(status, body)));

        var failure = catchThrowable(() -> await(listConversations(client(server))));

        assertThat(failure).hasMessage(message);
    }

    private static com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder json(int status, String body) {
        return aResponse()
                .withStatus(status)
                .withHeader("Content-Type", "application/json")
                .withBody(body);
    }

    private static java.util.concurrent.CompletableFuture<com.neo4jlabs.nams.conversation.ConversationPage>
            listConversations(MemoryClient client) {
        return client.shortTerm().listConversations(new ListConversations(20, null));
    }

    private static MemoryClient client(WireMockRuntimeInfo server) {
        return client(server, UnaryOperator.identity());
    }

    private static MemoryClient client(
            WireMockRuntimeInfo server, UnaryOperator<MemoryClientConfiguration.Builder> configure) {
        return MemoryClient.create(configure
                .apply(MemoryClientConfiguration.builder()
                        .baseUrl(server.getHttpBaseUrl() + "/v1")
                        .apiKey("nams_unit-test-key"))
                .build());
    }
}
