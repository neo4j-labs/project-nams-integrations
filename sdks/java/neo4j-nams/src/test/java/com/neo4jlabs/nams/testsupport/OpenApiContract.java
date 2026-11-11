package com.neo4jlabs.nams.testsupport;

import com.atlassian.oai.validator.OpenApiInteractionValidator;
import com.atlassian.oai.validator.wiremock.junit5.WireMockRequestResponseUtil;
import com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder;
import com.github.tomakehurst.wiremock.client.WireMock;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Locale;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;
import static org.junit.jupiter.api.Assumptions.abort;

public final class OpenApiContract {
    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private static final String VENDORED = readVendored();
    private static final String TIMESTAMP = Instant.parse("2026-08-26T09:15:30Z").toString();
    private static final int MAX_DEPTH = 8;
    private static JsonNode spec;
    private static Format format;
    private static OpenApiInteractionValidator validator;

    static {
        use(VENDORED);
    }

    private OpenApiContract() {}

    /** The contract this repository vendors from the hosted service. */
    public static String vendored() {
        return VENDORED;
    }

    /**
     * Validates and synthesizes against {@code document}, a Swagger 2.0 or OpenAPI 3.0 contract,
     * for the rest of this JVM.
     */
    public static void use(String document) {
        JsonNode parsed;
        try {
            parsed = MAPPER.readTree(document);
        } catch (JsonProcessingException notJson) {
            parsed = MAPPER.missingNode();
        }
        var detected = Format.of(parsed);
        if (detected == null || !parsed.path("paths").isObject()) {
            fail("the document is not a Swagger 2.0 or OpenAPI 3.0 contract: %.80s", document);
        }
        var built = OpenApiInteractionValidator.createForInlineApiSpecification(document).build();
        spec = parsed;
        format = detected;
        validator = built;
    }

    /** The contract a service publishes, or an aborted test when it cannot be fetched. */
    public static String published(URI location) throws InterruptedException {
        var request = HttpRequest.newBuilder(location)
                .timeout(Duration.ofSeconds(20))
                .GET()
                .build();
        var http = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).build();
        HttpResponse<String> response;
        try {
            response = http.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (IOException unreachable) {
            return abort(location + " is unreachable: " + unreachable.getMessage());
        }
        if (response.statusCode() / 100 != 2) {
            return abort(location + " returned " + response.statusCode());
        }
        return response.body();
    }

    /** A WireMock response for one operation: its declared status and a fully populated body. */
    public static ResponseDefinitionBuilder response(String method, String path) {
        var responses = operation(method, path).get("responses");
        return response(method, path, declaredSuccessStatus(responses, method, path));
    }

    /** A WireMock response for one operation with one of its declared statuses and a fully populated body. */
    public static ResponseDefinitionBuilder response(String method, String path, int status) {
        var responses = operation(method, path).get("responses");
        assertThat(responses.has(String.valueOf(status)))
                .as("%s %s declares no %d response", method, path, status).isTrue();
        var schema = format.responseSchema(responses.get(String.valueOf(status)));
        var response = WireMock.aResponse()
                .withStatus(status)
                .withHeader("Content-Type", "application/json");
        return schema == null
                ? response
                : response.withBody(synthesize(schema, "", 0).toString());
    }

    /** {@link #response(String, String)} with one top-level string field of the body replaced. */
    public static ResponseDefinitionBuilder response(String method, String path, String field, String value) {
        var response = response(method, path);
        var body = (ObjectNode) readJson(response.build().getBody());
        body.put(field, value);
        return response.withBody(body.toString());
    }

    /**
     * The contract cannot express this: no schema sets additionalProperties to false, so a
     * misspelled property name validates cleanly. Reject anything the request schema omits.
     */
    public static void assertOnlyDeclaredRequestProperties() {
        for (var event : WireMock.getAllServeEvents()) {
            var request = event.getRequest();
            var body = request.getBodyAsString();
            if (body == null || body.isBlank()) {
                continue;
            }
            var path = templateFor(request.getUrl());
            var schema = format.requestBodySchema(operation(request.getMethod().getName(), path));
            if (schema != null) {
                assertDeclared(readJson(body), schema, request.getMethod() + " " + path);
            }
        }
    }

    /**
     * WireMock validates asynchronously via its post-serve-action hook, well after this
     * assertion would run if it relied on that hook's accumulated report. Validate every
     * recorded exchange directly and synchronously instead, so there is no timing dependency.
     */
    public static void assertEveryExchangeMatchesTheContract() {
        for (var event : WireMock.getAllServeEvents()) {
            var request = event.getRequest();
            var report = validator.validate(
                    WireMockRequestResponseUtil.toRequest(request),
                    WireMockRequestResponseUtil.toResponse(event.getResponse()));
            assertThat(report.hasErrors())
                    .as("%s %s violated the contract: %s",
                            request.getMethod(), request.getUrl(), report.getMessages())
                    .isFalse();
        }
    }

    private static void assertDeclared(JsonNode actual, JsonNode schema, String where) {
        var resolved = resolve(schema);
        if (actual.isArray()) {
            var items = resolved.get("items");
            if (items != null) {
                actual.forEach(element -> assertDeclared(element, items, where));
            }
            return;
        }
        if (!actual.isObject()) {
            return;
        }
        var properties = resolved.get("properties");
        var additional = resolved.get("additionalProperties");
        for (var entry : actual.properties()) {
            var child = properties == null ? null : properties.get(entry.getKey());
            if (child != null) {
                assertDeclared(entry.getValue(), child, where + "." + entry.getKey());
                continue;
            }
            assertThat(additional != null
                            && (additional.isObject() || (additional.isBoolean() && additional.asBoolean())))
                    .as("%s sends undeclared property '%s'", where, entry.getKey())
                    .isTrue();
            if (additional.isObject()) {
                assertDeclared(entry.getValue(), additional, where + "." + entry.getKey());
            }
        }
    }

    private static JsonNode synthesize(JsonNode schema, String name, int depth) {
        var resolved = resolve(schema);
        if (depth > MAX_DEPTH) {
            return MAPPER.createObjectNode();
        }
        if (resolved.has("enum")) {
            return resolved.get("enum").get(0);
        }
        if (resolved.path("allOf").size() > 0) {
            return synthesize(resolved.get("allOf").get(0), name, depth + 1);
        }
        var type = resolved.path("type").asText("string");
        if ("array".equals(type)) {
            var array = MAPPER.createArrayNode();
            array.add(synthesize(resolved.get("items"), name, depth + 1));
            return array;
        }
        var properties = resolved.get("properties");
        if (properties != null) {
            var object = MAPPER.createObjectNode();
            for (var entry : properties.properties()) {
                object.set(entry.getKey(), synthesize(entry.getValue(), entry.getKey(), depth + 1));
            }
            return object;
        }
        return MAPPER.valueToTree(scalar(type, name));
    }

    /**
     * The document declares no format on any property, so these four naming conventions carry the
     * constraints this client actually binds: identities, times, roles, and statuses. Anything else
     * keeps the plain value its declared type implies.
     */
    private static Object scalar(String type, String name) {
        if (name.equals("id") || name.endsWith("Id") || name.endsWith("Ids")) {
            return UUID.randomUUID().toString();
        }
        if (name.endsWith("At")) {
            return TIMESTAMP;
        }
        if (name.equals("role")) {
            return "user";
        }
        if (name.equals("status")) {
            return "success";
        }
        return switch (type) {
            case "integer" -> 1;
            case "number" -> 0.5d;
            case "boolean" -> true;
            case "object" -> java.util.Map.of();
            default -> name.isEmpty() ? "value" : name;
        };
    }

    private static JsonNode resolve(JsonNode schema) {
        var reference = schema.get("$ref");
        if (reference == null) {
            return schema;
        }
        var target = spec.at(reference.asText().substring(1));
        assertThat(target.isMissingNode()).as("unresolved reference '%s'", reference.asText()).isFalse();
        return target;
    }

    private static JsonNode operation(String method, String path) {
        var operation = spec.get("paths").path(path).get(method.toLowerCase(Locale.ROOT));
        assertThat(operation).as("%s %s is not declared in the contract", method, path).isNotNull();
        return operation;
    }

    private static int declaredSuccessStatus(JsonNode responses, String method, String path) {
        var statuses = new ArrayList<Integer>();
        var codes = responses.fieldNames();
        while (codes.hasNext()) {
            var status = Integer.parseInt(codes.next());
            if (status >= 200 && status < 300) {
                statuses.add(status);
            }
        }
        if (statuses.isEmpty()) {
            return fail("%s %s declares no success response", method, path);
        }
        return statuses.stream().min(Integer::compareTo).orElseThrow();
    }

    /** Match a concrete request URL back to the templated path that declares it. */
    private static String templateFor(String url) {
        var actual = url.split("\\?", 2)[0].split("/");
        var candidates = spec.get("paths").fieldNames();
        while (candidates.hasNext()) {
            var candidate = candidates.next();
            var template = candidate.split("/");
            if (template.length != actual.length) {
                continue;
            }
            var matches = true;
            for (var i = 0; i < template.length; i++) {
                if (!template[i].startsWith("{") && !template[i].equals(actual[i])) {
                    matches = false;
                    break;
                }
            }
            if (matches) {
                return candidate;
            }
        }
        return fail("no declared path matches %s", url);
    }

    private enum Format {
        SWAGGER_2 {
            @Override
            JsonNode requestBodySchema(JsonNode operation) {
                for (var parameter : operation.path("parameters")) {
                    if ("body".equals(parameter.path("in").asText(""))) {
                        return parameter.get("schema");
                    }
                }
                return null;
            }

            @Override
            JsonNode responseSchema(JsonNode response) {
                return response.get("schema");
            }
        },
        OPENAPI_3 {
            @Override
            JsonNode requestBodySchema(JsonNode operation) {
                return jsonSchema(operation.path("requestBody"));
            }

            @Override
            JsonNode responseSchema(JsonNode response) {
                return jsonSchema(response);
            }
        };

        /**
         * swagger-request-validator 2.x validates OpenAPI 3.1 only in part, so a 3.1 document is
         * refused rather than validated loosely.
         */
        static Format of(JsonNode document) {
            if ("2.0".equals(document.path("swagger").asText())) {
                return SWAGGER_2;
            }
            if (document.path("openapi").asText().startsWith("3.0.")) {
                return OPENAPI_3;
            }
            return null;
        }

        private static JsonNode jsonSchema(JsonNode bodyOrResponse) {
            return bodyOrResponse.path("content").path("application/json").get("schema");
        }

        abstract JsonNode requestBodySchema(JsonNode operation);

        abstract JsonNode responseSchema(JsonNode response);
    }

    private static JsonNode readJson(String json) {
        try {
            return MAPPER.readTree(json);
        } catch (JsonProcessingException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    private static String readVendored() {
        try (var stream = OpenApiContract.class.getResourceAsStream("/openapi.json")) {
            assertThat(stream).as("openapi.json is missing from the test classpath").isNotNull();
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }
}
