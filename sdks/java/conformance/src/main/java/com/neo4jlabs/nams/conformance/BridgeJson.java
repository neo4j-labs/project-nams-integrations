package com.neo4jlabs.nams.conformance;

import com.neo4jlabs.nams.conversation.Conversation;
import com.neo4jlabs.nams.conversation.ConversationContext;
import com.neo4jlabs.nams.conversation.Message;
import com.neo4jlabs.nams.conversation.MessageRole;
import com.neo4jlabs.nams.conversation.NewMessage;
import com.neo4jlabs.nams.conversation.Observation;
import com.neo4jlabs.nams.conversation.Reflection;
import com.neo4jlabs.nams.conversation.SessionInfo;
import com.neo4jlabs.nams.entity.Entity;
import com.neo4jlabs.nams.entity.EntityGraph;
import com.neo4jlabs.nams.entity.EntityHistory;
import com.neo4jlabs.nams.entity.Fact;
import com.neo4jlabs.nams.entity.Preference;
import com.neo4jlabs.nams.entity.Relationship;
import com.neo4jlabs.nams.query.CypherResult;
import com.neo4jlabs.nams.reasoning.AgentStep;
import com.neo4jlabs.nams.reasoning.AgentStepExplanation;
import com.neo4jlabs.nams.reasoning.ConversationTrace;
import com.neo4jlabs.nams.reasoning.EntityProvenance;
import com.neo4jlabs.nams.reasoning.NewToolCall;
import com.neo4jlabs.nams.reasoning.ReasoningStep;
import com.neo4jlabs.nams.reasoning.ReasoningTrace;
import com.neo4jlabs.nams.reasoning.ToolCall;
import com.neo4jlabs.nams.reasoning.ToolCallStatus;
import com.neo4jlabs.nams.reasoning.ToolStats;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.function.Function;

/** Reads TCK request bodies into client inputs and writes client results in the TCK's JSON shapes. */
final class BridgeJson {
    private final JsonMapper mapper = JsonMapper.builder().build();

    static final class InvalidArgument extends IllegalArgumentException {
        InvalidArgument(String reason) { super(reason); }
    }

    ArrayNode array() { return mapper.createArrayNode(); }

    <T> ArrayNode array(List<T> values, Function<T, JsonNode> element) {
        var result = array();
        values.forEach(value -> result.add(element.apply(value)));
        return result;
    }

    ObjectNode object() { return mapper.createObjectNode(); }

    ObjectNode read(byte[] bytes) {
        if (bytes.length == 0) return object();
        JsonNode node;
        try { node = mapper.readTree(bytes); }
        catch (RuntimeException invalid) { throw new InvalidArgument("unreadable body"); }
        if (!(node instanceof ObjectNode object)) {
            throw new InvalidArgument("body must be an object");
        }
        return object;
    }

    byte[] write(JsonNode node) { return mapper.writeValueAsBytes(node); }

    String required(ObjectNode body, String name) {
        var value = body.get(name);
        if (value == null || !value.isString()) {
            throw new InvalidArgument(name + " must be a string");
        }
        return value.asString();
    }

    Optional<String> optional(ObjectNode body, String name) {
        var value = body.get(name);
        if (value == null || value.isNull()) return Optional.empty();
        if (!value.isString()) throw new InvalidArgument(name + " must be a string");
        return Optional.of(value.asString());
    }

    UUID uuid(ObjectNode body, String name) {
        var value = required(body, name);
        try {
            var id = UUID.fromString(value);
            if (id.toString().equalsIgnoreCase(value)) return id;
        } catch (IllegalArgumentException invalid) {
            // Report invalid UUIDs through the bridge's argument-error boundary.
        }
        throw new InvalidArgument(name + " must be a UUID");
    }

    double number(ObjectNode body, String name) {
        var value = optionalNumber(body, name);
        if (value == null) throw new InvalidArgument(name + " must be a number");
        return value;
    }

    Double optionalNumber(ObjectNode body, String name) {
        var value = body.get(name);
        if (value == null || value.isNull()) return null;
        if (!value.isNumber()) throw new InvalidArgument(name + " must be a number");
        return value.asDouble();
    }

    Boolean optionalBoolean(ObjectNode body, String name) {
        var value = body.get(name);
        if (value == null || value.isNull()) return null;
        if (!value.isBoolean()) throw new InvalidArgument(name + " must be a boolean");
        return value.asBoolean();
    }

    boolean flag(ObjectNode body, String name, boolean fallback) {
        var value = optionalBoolean(body, name);
        return value == null ? fallback : value;
    }

    OptionalInt limit(ObjectNode body) {
        return positive(body, "limit");
    }

    int limit(ObjectNode body, int fallback) {
        return limit(body).orElse(fallback);
    }

    int limit(ObjectNode body, String name, int fallback) {
        return positive(body, name).orElse(fallback);
    }

    private OptionalInt positive(ObjectNode body, String name) {
        var value = body.get(name);
        if (value == null || value.isNull()) return OptionalInt.empty();
        if (!value.isIntegralNumber() || !value.canConvertToInt() || value.asInt() < 1) {
            throw new InvalidArgument(name + " must be a positive integer");
        }
        return OptionalInt.of(Math.min(value.asInt(), 200));
    }

    MessageRole role(ObjectNode body) {
        var role = required(body, "role");
        for (var candidate : MessageRole.values()) {
            if (candidate.name().toLowerCase(Locale.ROOT).equals(role)) return candidate;
        }
        throw new InvalidArgument("unknown role");
    }

    NewMessage newMessage(ObjectNode body) {
        return new NewMessage(role(body), required(body, "content"), metadata(body));
    }

    List<NewMessage> newMessages(ObjectNode body) {
        var messages = body.get("messages");
        if (messages == null || !messages.isArray()) throw new InvalidArgument("messages must be an array");
        var result = new ArrayList<NewMessage>();
        for (var message : messages) {
            if (!(message instanceof ObjectNode object)) throw new InvalidArgument("each message must be an object");
            result.add(newMessage(object));
        }
        return result;
    }

    Map<String, String> metadata(ObjectNode body) {
        var metadata = body.get("metadata");
        if (metadata == null || metadata.isNull()) return Map.of();
        if (!metadata.isObject()) throw new InvalidArgument("metadata must be an object");
        var result = new HashMap<String, String>();
        for (var entry : metadata.properties()) {
            if (!entry.getValue().isString()) {
                throw new BridgeMethods.Gap("Java message metadata supports only string values");
            }
            result.put(entry.getKey(), entry.getValue().asString());
        }
        return result;
    }

    Map<String, Object> params(ObjectNode body) {
        return objectArgument(body, "params");
    }

    /** An optional JSON object argument as a map; absent or null reads as empty. */
    @SuppressWarnings("unchecked")
    Map<String, Object> objectArgument(ObjectNode body, String name) {
        var value = body.get(name);
        if (value == null || value.isNull()) return Map.of();
        if (!value.isObject()) throw new InvalidArgument(name + " must be an object");
        return mapper.convertValue(value, Map.class);
    }

    NewToolCall newToolCall(ObjectNode body) {
        var arguments = body.get("arguments");
        if (arguments == null || !arguments.isObject()) {
            throw new InvalidArgument("arguments must be an object");
        }
        var builder = NewToolCall.builder(required(body, "tool_name"), arguments.toString());
        var result = body.get("result");
        if (result != null && !result.isNull()) builder.output(result.toString());
        var status = body.get("status");
        if (status != null && !status.isNull()) {
            var found = false;
            for (var candidate : ToolCallStatus.values()) {
                if (status.isString() && candidate.name().toLowerCase(Locale.ROOT).equals(status.asString())) {
                    builder.status(candidate);
                    found = true;
                    break;
                }
            }
            if (!found) throw new InvalidArgument("unknown tool call status");
        }
        var duration = body.get("duration_ms");
        if (duration != null && !duration.isNull()) {
            if (!duration.isIntegralNumber() || !duration.canConvertToLong() || duration.asLong() < 0) {
                throw new InvalidArgument("duration_ms must be a non-negative integer in milliseconds");
            }
            builder.duration(Duration.ofMillis(duration.asLong()));
        }
        builder.error(optional(body, "error").orElse(null));
        return builder.build();
    }

    ObjectNode toolCall(ToolCall call) {
        var result = object().put("id", call.id().toString()).put("tool_name", call.toolName())
                .put("status", call.status().name().toLowerCase(Locale.ROOT))
                .put("error", call.error())
                .set("arguments", call.input() == null ? object() : mapper.readTree(call.input()))
                .set("result", call.output() == null ? null : mapper.readTree(call.output()));
        if (call.duration() == null) result.putNull("duration_ms");
        else result.put("duration_ms", call.duration().toMillis());
        return result;
    }

    ObjectNode message(Message message) {
        return object().put("id", message.id().toString())
                .put("role", message.role().name().toLowerCase(Locale.ROOT))
                .put("content", message.content()).putNull("timestamp")
                .set("metadata", mapper.valueToTree(message.metadata()));
    }

    ObjectNode conversation(String session, Conversation conversation, List<Message> messages) {
        var result = object().put("id", conversation.id().toString()).put("session_id", session);
        result.set("messages", array(messages, this::message));
        return result.put("title", conversation.title().orElse(null))
                .put("created_at", time(conversation.createdAt().orElse(null)))
                .put("updated_at", time(conversation.updatedAt().orElse(null)));
    }

    /** A Conversation read without its Messages; its session ID is its bound Session name, if any. */
    ObjectNode conversation(Conversation conversation, Sessions sessions) {
        return conversation(sessions.name(conversation.id()), conversation, List.of())
                .put("user_id", conversation.userId().orElse(null))
                .put("message_count", conversation.messageCount().orElse(null))
                .set("metadata", mapper.valueToTree(conversation.metadata()));
    }

    ObjectNode session(String name, SessionInfo session) {
        return object().put("session_id", name).put("message_count", session.messageCount())
                .put("created_at", time(session.createdAt()))
                .put("updated_at", time(session.updatedAt()));
    }

    ObjectNode observation(UUID conversationId, Observation observation) {
        return object().put("id", observation.id().toString()).put("conversation_id", conversationId.toString())
                .put("content", observation.content()).putNull("window_start").putNull("window_end")
                .putNull("created_at");
    }

    ObjectNode reflection(UUID conversationId, Reflection reflection) {
        return object().put("id", reflection.id().toString()).put("conversation_id", conversationId.toString())
                .put("content", reflection.content()).putNull("created_at");
    }

    ObjectNode context(UUID conversationId, ConversationContext context) {
        var result = object();
        result.set("reflections", array(context.reflections(), reflection -> reflection(conversationId, reflection)));
        result.set("observations", array(context.observations(),
                observation -> observation(conversationId, observation)));
        result.set("recent_messages", array(context.recentMessages(), this::message));
        return result;
    }

    ObjectNode entity(Entity entity) {
        return object().put("id", entity.id().toString()).put("name", entity.name()).put("type", entity.type())
                .putNull("subtype").put("description", entity.description()).putNull("embedding")
                .putNull("canonical_name").put("created_at", time(entity.createdAt()));
    }

    ObjectNode preference(Preference preference) {
        return object().put("id", preference.id().toString()).put("category", preference.category())
                .put("preference", preference.preference()).put("context", preference.context())
                .putNull("embedding");
    }

    ObjectNode fact(Fact fact) {
        return object().put("id", fact.id().toString()).put("subject", fact.subject())
                .put("predicate", fact.predicate()).put("object", fact.object()).putNull("embedding");
    }

    ObjectNode relationship(Relationship relationship) {
        var result = object().put("id", relationship.id())
                .put("source_id", relationship.sourceId().toString())
                .put("target_id", relationship.targetId().toString())
                .put("relationship_type", relationship.relationshipType());
        result.set("properties", object());
        return result;
    }

    ObjectNode history(EntityHistory history) {
        var result = object().put("entity_id", history.entityId().toString());
        result.set("mentions", array(history.mentions(), mention -> object()
                .put("conversation_id", mention.conversationId().toString())
                .put("message_id", mention.messageId() == null ? null : mention.messageId().toString())
                .put("content", mention.content()).put("timestamp", time(mention.timestamp()))));
        return result;
    }

    ObjectNode graph(EntityGraph graph) {
        var result = object();
        result.set("nodes", array(graph.nodes(), node -> object().put("id", node.id().toString())
                .put("name", node.name()).put("type", node.type())));
        result.set("edges", array(graph.edges(), edge -> object().put("id", edge.id())
                .put("source", edge.source().toString()).put("target", edge.target().toString())
                .put("type", edge.type())));
        return result;
    }

    ObjectNode trace(ReasoningTrace trace, Sessions sessions) {
        var result = object().put("id", trace.id().toString())
                .put("session_id", trace.sessionId() == null ? null : sessions.name(trace.sessionId()))
                .put("task", trace.task());
        result.set("steps", array(trace.steps(), this::step));
        return result.put("outcome", trace.outcome()).put("success", trace.success())
                .put("started_at", time(trace.startedAt())).put("completed_at", time(trace.completedAt()));
    }

    ObjectNode step(ReasoningStep step) {
        var result = object().put("id", step.id().toString()).put("trace_id", step.traceId().toString())
                .put("step_number", step.stepNumber()).put("thought", step.thought()).put("action", step.action())
                .put("observation", step.observation());
        result.set("tool_calls", array(step.toolCalls(), this::toolCall));
        return result;
    }

    ObjectNode toolStats(ToolStats stats) {
        return object().put("name", stats.name()).put("total_calls", stats.totalCalls())
                .put("successful_calls", stats.successfulCalls()).put("failed_calls", stats.failedCalls())
                .put("success_rate", stats.successRate()).put("avg_duration_ms", stats.avgDurationMs());
    }

    ObjectNode agentStep(AgentStep step) {
        return object().put("id", step.id().toString())
                .put("conversation_id", step.conversationId() == null ? null : step.conversationId().toString())
                .put("reasoning", step.reasoning()).put("action_taken", step.actionTaken())
                .put("result", step.result().orElse(null)).put("created_at", time(step.createdAt().orElse(null)));
    }

    ObjectNode explanation(AgentStepExplanation explanation) {
        var result = agentStep(explanation.step());
        result.set("tool_calls", array(explanation.toolCalls(), this::toolCall));
        result.set("influenced_entities", array(explanation.influencedEntities(), this::entity));
        return result;
    }

    ObjectNode conversationTrace(ConversationTrace trace) {
        var result = object().put("conversation_id", trace.conversationId().toString());
        result.set("steps", array(trace.steps(), this::agentStep));
        result.set("tool_calls", array(trace.toolCalls(), this::toolCall));
        return result;
    }

    ObjectNode provenance(EntityProvenance provenance) {
        var result = object().put("entity_id", provenance.entityId().toString());
        result.set("steps", array(provenance.steps(), this::agentStep));
        return result;
    }

    /** The TCK sends each row as a list in column order. */
    ObjectNode cypher(CypherResult cypher) {
        var result = object();
        result.set("columns", mapper.valueToTree(cypher.columns()));
        result.set("rows", array(cypher.rows(), row -> {
            var values = array();
            cypher.columns().forEach(column -> values.add(mapper.valueToTree(row.get(column))));
            return values;
        }));
        result.set("stats", mapper.valueToTree(cypher.stats()));
        return result;
    }

    String upstreamError(String excerpt) {
        try {
            var body = mapper.readTree(excerpt);
            var code = body == null ? null : body.get("error");
            return code != null && code.isString() ? " " + code.asString() : "";
        } catch (RuntimeException invalid) { return ""; }
    }

    private static String time(Instant instant) {
        return instant == null ? null : instant.toString();
    }
}
