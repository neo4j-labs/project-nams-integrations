package com.neo4jlabs.nams.testsupport;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.permanentRedirect;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.serviceUnavailable;
import static com.github.tomakehurst.wiremock.client.WireMock.stubFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Named.named;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import com.fasterxml.jackson.databind.json.JsonMapper;
import com.github.tomakehurst.wiremock.client.WireMock;
import com.github.tomakehurst.wiremock.http.Fault;
import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.opentest4j.TestAbortedException;

@WireMockTest
class OpenApiContractTest {
    private static final String PATH = "/v1/conversations";
    private static final String MESSAGES = "/v1/conversations/{id}/messages";
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String OPENAPI_3 = """
            {"openapi": "3.0.3", "info": {"title": "NAMS Memory API", "version": "3.0.0"},
             "paths": {
               "/v1/conversations": {"post": {
                 "requestBody": {"content": {"application/json": {
                   "schema": {"$ref": "#/components/schemas/handlers.createConversationRequest"}}}},
                 "responses": {"201": {"description": "Created", "content": {"application/json": {
                   "schema": {"$ref": "#/components/schemas/handlers.CreateConversationResponse"}}}}}}},
               "/v1/conversations/{id}/messages": {"get": {
                 "parameters": [
                   {"in": "path", "name": "id", "required": true, "schema": {"type": "string"}},
                   {"in": "query", "name": "limit", "schema": {"type": "integer"}}],
                 "responses": {"200": {"description": "OK", "content": {"application/json": {"schema": {
                   "type": "object",
                   "properties": {"messages": {"type": "array", "items": {
                     "type": "object", "properties": {"content": {"type": "string"}}}}}}}}}}}}},
             "components": {"schemas": {
               "handlers.createConversationRequest": {
                 "type": "object", "properties": {"metadata": {"type": "object"}}},
               "handlers.CreateConversationResponse": {
                 "type": "object", "properties": {"id": {"type": "string"}}}}}}
            """;

    private static final String SWAGGER_2 = """
            {"swagger": "2.0", "info": {"title": "NAMS Memory API", "version": "2.0.1"},
             "paths": {"/v1/conversations": {"post": {
               "parameters": [{"in": "body", "name": "body", "required": true,
                 "schema": {"$ref": "#/definitions/handlers.createConversationRequest"}}],
               "responses": {"201": {"description": "Created",
                 "schema": {"$ref": "#/definitions/handlers.CreateConversationResponse"}}}}}},
             "definitions": {
               "handlers.createConversationRequest": {
                 "type": "object", "properties": {"metadata": {"type": "object"}}},
               "handlers.CreateConversationResponse": {
                 "type": "object", "properties": {"id": {"type": "string"}}}}}
            """;
    private static final String SEARCH = "/v1/conversations/c-1/search";

    static Stream<Arguments> contracts() {
        return Stream.of(arguments(named("Swagger 2.0", SWAGGER_2)), arguments(named("OpenAPI 3.0", OPENAPI_3)));
    }

    @AfterEach
    void restoreThePinnedContract() {
        OpenApiContract.use(OpenApiContract.pinned());
    }

    @Test
    void thePinnedContractIsTheRepositorysOpenApi3Spec() throws Exception {
        assertThat(JSON.readTree(OpenApiContract.pinned()).path("openapi").asText())
                .startsWith("3.0.");
        assertThat(OpenApiContract.pinned())
                .isEqualTo(java.nio.file.Files.readString(
                        OpenApiContract.contractDirectory().resolve("nams-openapi.json")));
    }

    @Test
    void acceptsARequestThatThePinnedSpecDeclares(WireMockRuntimeInfo server) throws Exception {
        send(server, "POST", SEARCH, "{\"query\":\"hotels\",\"limit\":5}", true);
        var request = WireMock.getAllServeEvents().get(0).getRequest();

        assertThat(OpenApiContract.operationOf(request)).isEqualTo("POST /v1/conversations/{id}/search");
        assertThat(OpenApiContract.violations(request)).isEmpty();
    }

    static Stream<Arguments> undeclared() {
        return Stream.of(
                arguments("POST", SEARCH, "{\"query\":\"hotels\",\"threshold\":0.5}", true, "threshold"),
                arguments("GET", "/v1/conversations/c-1/messages?limit=many", null, true, "limit"),
                arguments("GET", "/v1/auth/api-keys?workspace_id=w-1", null, true, "workspace_id"),
                arguments("GET", "/v1/conversations/c-1/messages", null, false, "Authorization"),
                arguments("GET", "/v1/nowhere", null, true, "no operation of the pinned spec matches"));
    }

    @ParameterizedTest
    @MethodSource("undeclared")
    void rejectsWhatThePinnedSpecDoesNotDeclare(
            String method, String url, String body, boolean authorized, String named, WireMockRuntimeInfo server)
            throws Exception {
        send(server, method, url, body, authorized);
        var request = WireMock.getAllServeEvents().get(0).getRequest();

        assertThat(String.join("\n", OpenApiContract.violations(request))).contains(named);
    }

    @Test
    void checksAResponseBodyAgainstTheSpec() {
        var operation = "POST /v1/conversations/{id}/search";
        var fixture = OpenApiContract.fixture(operation);

        assertThat(OpenApiContract.responseViolations(operation, fixture.status(), fixture.body()))
                .isEmpty();
        assertThat(String.join("\n", OpenApiContract.responseViolations(operation, 200, "{\"messages\":[{\"id\":1}]}")))
                .contains("id");
    }

    /** A fixture holds JSON only, so the fixture of a file response has no body, as contract/fixtures.test.js reads it. */
    @Test
    void acceptsAFileResponseWithoutABody() {
        assertThat(OpenApiContract.responseViolations("GET /v1/skills/{id}/download", 200, null))
                .isEmpty();
    }

    private static void send(WireMockRuntimeInfo server, String method, String url, String body, boolean authorized)
            throws Exception {
        var builder = HttpRequest.newBuilder(URI.create(server.getHttpBaseUrl() + url))
                .method(
                        method,
                        body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        if (body != null) {
            builder.header("Content-Type", "application/json");
        }
        if (authorized) {
            builder.header("Authorization", "Bearer nams_contract-test");
        }
        HttpClient.newHttpClient().send(builder.build(), HttpResponse.BodyHandlers.discarding());
    }

    @ParameterizedTest
    @MethodSource("contracts")
    void rejectsUndeclaredPropertyInCreateConversationRequest(String contract, WireMockRuntimeInfo server)
            throws Exception {
        OpenApiContract.use(contract);
        stubFor(post(urlEqualTo(PATH)).willReturn(OpenApiContract.response("post", PATH)));
        // "metdata" deliberately misspells the declared "metadata" property.
        var request = HttpRequest.newBuilder(URI.create(server.getHttpBaseUrl() + PATH))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"metdata\":{\"title\":\"Find hotels in Zermatt\"}}"))
                .build();
        HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.discarding());

        assertThatThrownBy(OpenApiContract::assertOnlyDeclaredRequestProperties)
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("POST " + PATH + " sends undeclared property 'metdata'");
    }

    @Test
    void rejectsAnOpenApi3QueryParameterOfTheWrongType(WireMockRuntimeInfo server) throws Exception {
        OpenApiContract.use(OPENAPI_3);
        stubFor(get(urlPathMatching("/v1/conversations/[^/]+/messages"))
                .willReturn(OpenApiContract.response("get", MESSAGES)));
        var request = HttpRequest.newBuilder(
                        URI.create(server.getHttpBaseUrl() + "/v1/conversations/c-1/messages?limit=many"))
                .GET()
                .build();
        HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.discarding());

        assertThatThrownBy(OpenApiContract::assertEveryExchangeMatchesTheContract)
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("GET /v1/conversations/c-1/messages?limit=many violated the contract")
                .hasMessageContaining("limit");
    }

    @Test
    void synthesizesTheResponseBodyThatAnOpenApi3OperationDeclares() throws Exception {
        OpenApiContract.use(OPENAPI_3);

        var response = OpenApiContract.response("get", MESSAGES).build();

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(JSON.readTree(response.getBody()).at("/messages/0/content").isTextual())
                .isTrue();
    }

    @Test
    void resolvesAnOpenApi3ReferenceToComponentSchemas() throws Exception {
        OpenApiContract.use(OPENAPI_3);

        var response = OpenApiContract.response("post", PATH).build();

        assertThat(response.getStatus()).isEqualTo(201);
        assertThat(JSON.readTree(response.getBody()).path("id").isTextual()).isTrue();
    }

    @Test
    void skipsWhenThePublishedContractIsUnavailable(WireMockRuntimeInfo server) {
        stubFor(get(urlEqualTo("/openapi.json")).willReturn(serviceUnavailable()));

        assertThatThrownBy(() -> OpenApiContract.published(URI.create(server.getHttpBaseUrl() + "/openapi.json")))
                .isInstanceOf(TestAbortedException.class)
                .hasMessageContaining("503");
    }

    @Test
    void skipsWhenThePublishedContractIsUnreachable(WireMockRuntimeInfo server) {
        stubFor(get(urlEqualTo("/openapi.json")).willReturn(aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER)));

        assertThatThrownBy(() -> OpenApiContract.published(URI.create(server.getHttpBaseUrl() + "/openapi.json")))
                .isInstanceOf(TestAbortedException.class)
                .hasMessageContaining("unreachable");
    }

    @Test
    void failsAnOperationTheContractInUseDoesNotDeclare() {
        OpenApiContract.use("""
                {"swagger": "2.0", "info": {"title": "NAMS Memory API", "version": "3.0.0"},
                 "paths": {"/v1/health": {"get": {"responses": {"200": {"description": "OK"}}}}},
                 "definitions": {}}
                """);

        assertThatThrownBy(() -> OpenApiContract.response("post", PATH))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("post " + PATH + " is not declared in the contract");
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "<!DOCTYPE html><html lang=\"en\"><head><meta charSet=\"utf-8\"/></head></html>",
                "{\"message\": \"Not Found\"}",
                "{\"openapi\": \"3.1.0\", \"info\": {\"title\": \"NAMS\", \"version\": \"3.0.0\"}, \"paths\": {}}"
            })
    void failsADocumentThatIsNotAContract(String document) {
        assertThatThrownBy(() -> OpenApiContract.use(document))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("is not a Swagger 2.0 or OpenAPI 3.0 contract");
    }

    @Test
    void followsARedirectToThePublishedContract(WireMockRuntimeInfo server) {
        stubFor(get(urlEqualTo("/openapi.json")).willReturn(permanentRedirect("/v2/openapi.json")));
        stubFor(get(urlEqualTo("/v2/openapi.json")).willReturn(okJson(OpenApiContract.pinned())));

        assertThatNoException()
                .isThrownBy(() -> OpenApiContract.use(
                        OpenApiContract.published(URI.create(server.getHttpBaseUrl() + "/openapi.json"))));
    }
}
