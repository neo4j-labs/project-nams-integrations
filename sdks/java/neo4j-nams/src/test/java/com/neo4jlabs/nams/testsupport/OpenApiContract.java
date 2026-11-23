package com.neo4jlabs.nams.testsupport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;
import static org.junit.jupiter.api.Assumptions.abort;

import com.atlassian.oai.validator.OpenApiInteractionValidator;
import com.atlassian.oai.validator.model.Request;
import com.atlassian.oai.validator.model.SimpleResponse;
import com.atlassian.oai.validator.report.ValidationReport;
import com.atlassian.oai.validator.wiremock.junit5.WireMockRequestResponseUtil;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder;
import com.github.tomakehurst.wiremock.client.WireMock;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

public final class OpenApiContract {
    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private static final String PINNED = readPinned();
    private static final String TIMESTAMP =
            Instant.parse("2026-08-26T09:15:30Z").toString();
    private static final int MAX_DEPTH = 8;
    private static JsonNode spec;
    private static Format format;
    private static OpenApiInteractionValidator validator;

    static {
        use(PINNED);
    }

    private OpenApiContract() {}

    /** The pinned spec, {@code contract/nams-openapi.json}, that every SDK of this repository is tested against. */
    public static String pinned() {
        return PINNED;
    }

    /** The repository's {@code contract} directory, found from the working directory up. */
    public static Path contractDirectory() {
        for (var dir = Path.of("").toAbsolutePath(); dir != null; dir = dir.getParent()) {
            var candidate = dir.resolve("contract");
            if (Files.isRegularFile(candidate.resolve("nams-openapi.json"))) {
                return candidate;
            }
        }
        return fail("contract/nams-openapi.json is not above %s", Path.of("").toAbsolutePath());
    }

    /** A response of the pinned spec that every SDK maps: {@code body} is its JSON text, or null. */
    public record Fixture(String operation, int status, String body) {}

    public static String fixtureName(String operation) {
        var parts = operation.split(" ", 2);
        return parts[0].toLowerCase(Locale.ROOT)
                + parts[1].replace("{", "").replace("}", "").replace('/', '-') + ".json";
    }

    public static Fixture fixture(String operation) {
        var node = readJson(readFile(contractDirectory().resolve("fixtures").resolve(fixtureName(operation))));
        var body = node.get("body");
        return new Fixture(
                node.get("operation").asText(),
                node.get("status").asInt(),
                body == null || body.isNull() ? null : body.toString());
    }

    /**
     * The methods that {@code contract/coverage.json} maps for a language, each with its operation. A method
     * that sends two operations has one entry for each, named {@code method (OPERATION)}.
     */
    public static Map<String, String> coverage(String language) {
        var byMethod = new LinkedHashMap<String, List<String>>();
        var manifest = readJson(readFile(contractDirectory().resolve("coverage.json")));
        for (var entry : manifest.properties()) {
            var method = entry.getValue().path(language).asText("pending");
            if (!method.equals("pending")) {
                byMethod.computeIfAbsent(method, m -> new ArrayList<>()).add(entry.getKey());
            }
        }
        var tests = new LinkedHashMap<String, String>();
        byMethod.forEach((method, operations) -> operations.forEach(
                operation -> tests.put(operations.size() == 1 ? method : method + " (" + operation + ")", operation)));
        return tests;
    }

    /** The operation ({@code METHOD /path}) that a recorded request matches, or null. */
    public static String operationOf(LoggedRequest request) {
        var template = matchTemplate(request.getMethod().getName(), request.getUrl());
        return template == null ? null : request.getMethod().getName() + " " + template;
    }

    /** The ways a recorded request breaks the contract in use: empty when it matches. */
    public static List<String> violations(LoggedRequest request) {
        var method = request.getMethod().getName();
        var template = matchTemplate(method, request.getUrl());
        var errors = new ArrayList<String>();
        if (template == null) {
            errors.add(method + " " + request.getUrl() + ": no operation of the pinned spec matches");
            return errors;
        }
        var operation = operation(method, template);
        var declared = new ArrayList<String>();
        operation.path("parameters").forEach(p -> {
            if ("query".equals(p.path("in").asText())) {
                declared.add(p.path("name").asText());
            }
        });
        request.getQueryParams().keySet().stream()
                .filter(name -> !declared.contains(name))
                .forEach(name -> errors.add("query parameter " + name + " is not declared"));
        var report = validator.validateRequest(WireMockRequestResponseUtil.toRequest(request));
        report.getMessages().stream()
                .filter(m -> m.getLevel() == ValidationReport.Level.ERROR)
                .forEach(m -> errors.add(describe(m)));
        var body = request.getBodyAsString();
        var schema = format.requestBodySchema(operation);
        if (body != null && !body.isBlank() && schema != null) {
            declaredViolations(readJson(body), schema, method + " " + template, errors);
        }
        return errors;
    }

    /** The ways a response body (JSON text, or null) breaks the schema of one status of an operation. */
    public static List<String> responseViolations(String operation, int status, String body) {
        var parts = operation.split(" ", 2);
        var declared = operation(parts[0], parts[1]).path("responses").get(String.valueOf(status));
        if (body == null && declared != null && format.responseSchema(declared) == null) {
            return List.of();
        }
        var response = SimpleResponse.Builder.status(status);
        if (body != null) {
            response.withContentType("application/json").withBody(body);
        }
        var report = validator.validateResponse(
                parts[1], Request.Method.valueOf(parts[0].toUpperCase(Locale.ROOT)), response.build());
        var errors = new ArrayList<String>();
        report.getMessages().stream()
                .filter(m -> m.getLevel() == ValidationReport.Level.ERROR)
                .forEach(m -> errors.add(describe(m)));
        return errors;
    }

    private static String describe(ValidationReport.Message message) {
        if (message.getKey().startsWith("validation.request.security")) {
            return "the Authorization header that the operation's security requires is missing";
        }
        var parameter = message.getContext()
                .flatMap(ValidationReport.MessageContext::getParameter)
                .map(p -> p.getIn() + " parameter " + p.getName() + ": ")
                .orElse("");
        return parameter + message.getKey() + ": " + message.getMessage();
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
        var built = OpenApiInteractionValidator.createForInlineApiSpecification(document)
                .build();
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
        var http = HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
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
                .as("%s %s declares no %d response", method, path, status)
                .isTrue();
        var schema = format.responseSchema(responses.get(String.valueOf(status)));
        var response = WireMock.aResponse().withStatus(status).withHeader("Content-Type", "application/json");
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
                var undeclared = new ArrayList<String>();
                declaredViolations(readJson(body), schema, request.getMethod() + " " + path, undeclared);
                assertThat(undeclared).as(String.join("; ", undeclared)).isEmpty();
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
                    .as("%s %s violated the contract: %s", request.getMethod(), request.getUrl(), report.getMessages())
                    .isFalse();
        }
    }

    private static void declaredViolations(JsonNode actual, JsonNode schema, String where, List<String> errors) {
        var resolved = resolve(schema);
        // The spec wraps a $ref in a one-member allOf to give it a description.
        if (resolved.path("allOf").size() == 1) {
            declaredViolations(actual, resolved.get("allOf").get(0), where, errors);
            return;
        }
        if (actual.isArray()) {
            var items = resolved.get("items");
            if (items != null) {
                actual.forEach(element -> declaredViolations(element, items, where, errors));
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
                declaredViolations(entry.getValue(), child, where + "." + entry.getKey(), errors);
                continue;
            }
            if (additional == null || !(additional.isObject() || (additional.isBoolean() && additional.asBoolean()))) {
                errors.add(String.format("%s sends undeclared property '%s'", where, entry.getKey()));
                continue;
            }
            if (additional.isObject()) {
                declaredViolations(entry.getValue(), additional, where + "." + entry.getKey(), errors);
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
     * keeps the plain value its declared type implies. NAMS names three identities without an id
     * suffix: {@code merged_into} and {@code duplicate_of}, and {@code mergedInto}.
     */
    private static Object scalar(String type, String name) {
        if (name.equals("id")
                || name.endsWith("Id")
                || name.endsWith("Ids")
                || name.equals("merged_into")
                || name.equals("duplicate_of")
                || name.equals("mergedInto")) {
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
        assertThat(target.isMissingNode())
                .as("unresolved reference '%s'", reference.asText())
                .isFalse();
        return target;
    }

    private static JsonNode operation(String method, String path) {
        var operation = spec.get("paths").path(path).get(method.toLowerCase(Locale.ROOT));
        assertThat(operation)
                .as("%s %s is not declared in the contract", method, path)
                .isNotNull();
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
        var template = matchTemplate(null, url);
        return template != null ? template : fail("no declared path matches %s", url);
    }

    /** The templated path of a method and URL; a literal segment wins over a parameter. */
    private static String matchTemplate(String method, String url) {
        var actual = url.split("\\?", 2)[0].split("/", -1);
        String best = null;
        long bestParameters = Long.MAX_VALUE;
        for (Iterator<String> candidates = spec.get("paths").fieldNames(); candidates.hasNext(); ) {
            var candidate = candidates.next();
            var template = candidate.split("/", -1);
            if (template.length != actual.length) {
                continue;
            }
            if (method != null && !spec.get("paths").get(candidate).has(method.toLowerCase(Locale.ROOT))) {
                continue;
            }
            var matches = true;
            for (var i = 0; i < template.length; i++) {
                if (!template[i].startsWith("{") && !template[i].equals(actual[i])) {
                    matches = false;
                    break;
                }
            }
            var parameters = java.util.Arrays.stream(template)
                    .filter(segment -> segment.startsWith("{"))
                    .count();
            if (matches && parameters < bestParameters) {
                best = candidate;
                bestParameters = parameters;
            }
        }
        return best;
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

    private static String readPinned() {
        return readFile(contractDirectory().resolve("nams-openapi.json"));
    }

    private static String readFile(Path file) {
        try {
            return Files.readString(file);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }
}
