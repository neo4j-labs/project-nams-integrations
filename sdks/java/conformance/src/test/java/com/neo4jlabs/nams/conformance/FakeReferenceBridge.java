package com.neo4jlabs.nams.conformance;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * An in-memory stand-in for the TCK reference bridge: it keeps messages per
 * {@code session_id} in insertion order and records every request it receives.
 */
final class FakeReferenceBridge implements AutoCloseable {
    private static final JsonMapper JSON = JsonMapper.builder().build();

    record Request(String method, JsonNode body) {}

    private final HttpServer server;
    private final Map<String, List<ObjectNode>> sessions = new LinkedHashMap<>();
    private final List<Request> requests = new ArrayList<>();
    private final Map<String, String> canned = new LinkedHashMap<>();

    FakeReferenceBridge() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", this::serve);
        server.start();
    }

    String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    synchronized void reset() {
        sessions.clear();
        requests.clear();
        canned.clear();
    }

    /** Answers every later call of {@code method} with {@code json} and HTTP 200, or with 204 when it is empty. */
    synchronized void respond(String method, String json) {
        canned.put(method, json);
    }

    synchronized List<Request> requests(String method) {
        return requests.stream().filter(request -> request.method().equals(method)).toList();
    }

    synchronized int requestCount() {
        return requests.size();
    }

    synchronized int sessionCount() {
        return sessions.size();
    }

    synchronized void addSession(String sessionId, String content) {
        sessions.computeIfAbsent(sessionId, ignored -> new ArrayList<>()).add(message(content, "user", null));
    }

    private void serve(HttpExchange exchange) throws IOException {
        try (exchange) {
            var method = exchange.getRequestURI().getPath().substring(1);
            var body = (ObjectNode) JSON.readTree(exchange.getRequestBody().readAllBytes());
            JsonNode response;
            var status = 200;
            synchronized (this) {
                requests.add(new Request(method, body));
                response = canned.containsKey(method)
                        ? (canned.get(method).isEmpty() ? null : JSON.readTree(canned.get(method))) : switch (method) {
                    case "add_message" -> addMessage(body);
                    case "get_conversation" -> conversation(body);
                    case "list_sessions" -> listSessions(body);
                    case "clear_session" -> {
                        sessions.remove(body.get("session_id").asString());
                        yield null;
                    }
                    case "clear_all_data" -> {
                        sessions.clear();
                        yield null;
                    }
                    case "record_tool_call" -> toolCall(body);
                    case "search_entities" -> searchEntities();
                    default -> {
                        status = 404;
                        yield JSON.createObjectNode().put("error", "404: Not Found");
                    }
                };
            }
            if (response == null) {
                exchange.sendResponseHeaders(204, -1);
                return;
            }
            var bytes = JSON.writeValueAsBytes(response);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
        }
    }

    private ObjectNode addMessage(ObjectNode body) {
        var message = message(body.get("content").asString(), body.get("role").asString(), body.get("metadata"));
        sessions.computeIfAbsent(body.get("session_id").asString(), ignored -> new ArrayList<>()).add(message);
        return message;
    }

    private ObjectNode conversation(ObjectNode body) {
        var messages = sessions.getOrDefault(body.get("session_id").asString(), List.of());
        var limit = body.has("limit") ? body.get("limit").asInt() : 1000;
        var result = JSON.createObjectNode().put("id", UUID.randomUUID().toString())
                .put("session_id", body.get("session_id").asString()).putNull("title")
                .put("created_at", "2026-11-09T10:00:00.000000Z").putNull("updated_at");
        var array = result.putArray("messages");
        messages.stream().limit(limit).forEach(array::add);
        return result;
    }

    private ArrayNode listSessions(ObjectNode body) {
        var result = JSON.createArrayNode();
        sessions.entrySet().stream().limit(body.get("limit").asInt()).forEach(session -> result.addObject()
                .put("session_id", session.getKey()).put("message_count", session.getValue().size())
                .put("created_at", "2026-11-09T10:00:00.000000Z").putNull("updated_at"));
        return result;
    }

    private ObjectNode toolCall(ObjectNode body) {
        var result = JSON.createObjectNode().put("id", "3b3af5b6-2bff-41fc-bdb2-c72e63822d47")
                .put("tool_name", "stored_" + body.get("tool_name").asString())
                .put("status", body.path("status").asString("success"));
        result.set("error", body.get("error"));
        result.set("arguments", body.get("arguments"));
        result.set("result", body.get("result"));
        result.set("duration_ms", body.get("duration_ms"));
        return result;
    }

    private ArrayNode searchEntities() {
        var result = JSON.createArrayNode();
        result.addObject().put("id", "5f1d0c3a-3c0e-4f43-9a65-8b8f2a6f4a10").put("name", "Acme")
                .put("type", "ORGANIZATION").putNull("subtype").put("description", "A company")
                .putNull("embedding").putNull("canonical_name").put("created_at", "2026-11-09T10:00:00Z");
        return result;
    }

    private static ObjectNode message(String content, String role, JsonNode metadata) {
        var message = JSON.createObjectNode().put("id", UUID.randomUUID().toString()).put("role", role)
                .put("content", content).put("timestamp", Instant.now().toString()).putNull("embedding");
        message.set("metadata", metadata == null || metadata.isNull() ? JSON.createObjectNode() : metadata);
        return message;
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
