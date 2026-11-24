package com.neo4jlabs.nams.conformance;

import com.neo4jlabs.nams.MemoryClient;
import com.neo4jlabs.nams.conversation.CreateConversation;
import com.neo4jlabs.nams.conversation.ListConversations;
import com.neo4jlabs.nams.conversation.MessageSearch;
import com.neo4jlabs.nams.entity.EntityLookup;
import com.neo4jlabs.nams.entity.EntitySearch;
import com.neo4jlabs.nams.entity.EntityUpdate;
import com.neo4jlabs.nams.entity.GetEntityGraph;
import com.neo4jlabs.nams.entity.ListEntities;
import com.neo4jlabs.nams.entity.NewEntity;
import com.neo4jlabs.nams.entity.NewPreference;
import com.neo4jlabs.nams.entity.NewRelationship;
import com.neo4jlabs.nams.entity.PreferenceSearch;
import com.neo4jlabs.nams.entity.RelatedEntityLookup;
import com.neo4jlabs.nams.reasoning.ListTraces;
import com.neo4jlabs.nams.reasoning.NewAgentStep;
import com.neo4jlabs.nams.reasoning.NewReasoningStep;
import com.neo4jlabs.nams.reasoning.TraceCompletion;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/** Carries each Bridge Method through the Java client, translating the TCK's names and shapes. */
final class BridgeMethods {
    static final Duration TIMEOUT = Duration.ofSeconds(20);
    private final Map<String, BridgeMethod> methods = new HashMap<>();

    BridgeMethods(MemoryClient client, BridgeJson json) {
        var sessions = new Sessions(client);
        var shortTerm = client.shortTerm();
        var longTerm = client.longTerm();
        var reasoning = client.reasoning();

        methods.put("setup", body -> json.object().put("ok", true).put("protocol_version", "0.2.0"));
        methods.put("teardown", body -> null);
        methods.put("clear_all_data", body -> {
            await(client.clearAllData());
            sessions.forgetAll();
            return null;
        });

        methods.put("add_message", body -> json.message(await(shortTerm.addMessage(
                sessions.bind(json.required(body, "session_id")), json.newMessage(body)))));
        methods.put("get_conversation", body -> {
            var session = json.required(body, "session_id");
            var limit = json.limit(body);
            var id = sessions.bind(session);
            var history = await(limit.isPresent()
                    ? shortTerm.getConversation(id, limit.getAsInt()) : shortTerm.getConversation(id));
            return json.conversation(session, history.conversation(), history.messages());
        });
        methods.put("search_messages", body -> json.array(await(shortTerm.searchMessages(new MessageSearch(
                json.required(body, "query"), json.optional(body, "session_id").map(sessions::bind).orElse(null),
                json.limit(body, 10), json.optionalNumber(body, "threshold"), null))), json::message));
        methods.put("list_sessions", body -> {
            var result = json.array();
            sessions.all(json.limit(body, 100)).forEach((name, session) -> result.add(json.session(name, session)));
            return result;
        });
        methods.put("delete_message", body -> json.object()
                .put("deleted", await(shortTerm.deleteMessage(json.uuid(body, "message_id")))));
        methods.put("clear_session", body -> {
            await(shortTerm.clearSession(sessions.bind(json.required(body, "session_id"))));
            return null;
        });

        methods.put("add_entity", body -> json.entity(await(longTerm.addEntity(new NewEntity(
                json.required(body, "name"), json.required(body, "entity_type"),
                json.optional(body, "description").orElse(null), null)))));
        methods.put("add_preference", body -> json.preference(await(longTerm.addPreference(new NewPreference(
                json.required(body, "category"), json.required(body, "preference"),
                json.optional(body, "context").orElse(null))))));
        methods.put("add_fact", body -> json.fact(await(longTerm.addFact(json.required(body, "subject"),
                json.required(body, "predicate"), json.required(body, "obj")))));
        methods.put("search_entities", body -> json.array(await(longTerm.searchEntities(
                new EntitySearch(json.required(body, "query"), null, json.limit(body, 10), null))), json::entity));
        methods.put("search_preferences", body -> json.array(await(longTerm.searchPreferences(new PreferenceSearch(
                json.required(body, "query"), json.optional(body, "category").orElse(null),
                json.limit(body, 10)))), json::preference));
        methods.put("get_entity_by_name", body -> await(longTerm.getEntityByName(
                        new EntityLookup(json.required(body, "name"), null, null)))
                .map(json::entity).orElse(null));
        methods.put("get_related_entities", body -> json.array(await(longTerm.getRelatedEntities(
                new RelatedEntityLookup(json.uuid(body, "entity_id"),
                        json.optional(body, "relationship_type").orElse(null), json.limit(body, "depth", 1), null,
                        null)))
                .entities(), related -> json.entity(related.entity())));

        methods.put("start_trace", body -> json.trace(await(reasoning.startTrace(
                sessions.bind(json.required(body, "session_id")), json.required(body, "task"))), sessions));
        methods.put("add_step", body -> json.step(await(reasoning.addStep(json.uuid(body, "trace_id"),
                new NewReasoningStep(json.optional(body, "thought").orElse(null),
                        json.optional(body, "action").orElse(null),
                        json.optional(body, "observation").orElse(null))))));
        methods.put("record_tool_call", body -> json.toolCall(await(reasoning.recordToolCall(
                json.uuid(body, "step_id"), json.newToolCall(body)))));
        methods.put("complete_trace", body -> json.trace(await(reasoning.completeTrace(json.uuid(body, "trace_id"),
                new TraceCompletion(json.optional(body, "outcome").orElse(null),
                        json.optionalBoolean(body, "success")))), sessions));
        methods.put("get_trace_with_steps", body -> await(reasoning.getTraceWithSteps(json.uuid(body, "trace_id")))
                .map(trace -> json.trace(trace, sessions)).orElse(null));
        methods.put("list_traces", body -> {
            var limit = json.limit(body);
            return json.array(await(reasoning.listTraces(new ListTraces(
                            json.optional(body, "session_id").map(sessions::bind).orElse(null),
                            limit.isPresent() ? limit.getAsInt() : null, null, null)))
                    .traces(), trace -> json.trace(trace, sessions));
        });
        methods.put("get_tool_stats", body -> json.array(await(reasoning.getToolStats(
                json.optional(body, "tool_name").orElse(null))), json::toolStats));

        methods.put("add_relationship", body -> json.relationship(await(longTerm.addRelationship(new NewRelationship(
                json.uuid(body, "source_id"), json.uuid(body, "target_id"), json.required(body, "relationship_type"),
                null, json.objectArgument(body, "properties"), null)))));
        methods.put("merge_duplicate_entities", body -> json.entity(await(longTerm.mergeDuplicateEntities(
                json.uuid(body, "source_id"), json.uuid(body, "target_id"),
                json.optional(body, "canonical_name").orElse(null)))));
        methods.put("get_similar_traces", body -> json.array(await(reasoning.getSimilarTraces(
                json.required(body, "task"), json.limit(body, 5), json.flag(body, "success_only", true), null)),
                trace -> json.trace(trace, sessions)));

        methods.put("create_conversation", body -> json.conversation(await(shortTerm.createConversation(
                new CreateConversation(json.optional(body, "user_id").orElse(null), json.metadata(body)))),
                sessions));
        methods.put("list_conversations", body -> json.array(await(shortTerm.listConversations(
                new ListConversations(json.limit(body, 100), null))).conversations(), conversation -> json.conversation(
                conversation, sessions)));
        methods.put("get_conversation_metadata", body -> json.conversation(await(shortTerm.getConversationMetadata(
                json.uuid(body, "conversation_id"))), sessions));
        methods.put("delete_conversation", body -> {
            await(shortTerm.deleteConversation(json.uuid(body, "conversation_id")));
            return null;
        });
        methods.put("get_context", body -> {
            var id = json.uuid(body, "conversation_id");
            return json.context(id, await(shortTerm.getContext(id)));
        });
        methods.put("bulk_add_messages", body -> json.array(await(shortTerm.bulkAddMessages(
                json.uuid(body, "conversation_id"), json.newMessages(body))), json::message));
        methods.put("get_observations", body -> {
            var id = json.uuid(body, "conversation_id");
            var limit = json.limit(body);
            return json.array(await(limit.isPresent() ? shortTerm.getObservations(id, limit.getAsInt())
                    : shortTerm.getObservations(id)), observation -> json.observation(id, observation));
        });
        methods.put("get_reflections", body -> {
            var id = json.uuid(body, "conversation_id");
            return json.array(await(shortTerm.getReflections(id)), reflection -> json.reflection(id, reflection));
        });

        methods.put("list_entities", body -> {
            var limit = json.limit(body);
            return json.array(await(longTerm.listEntities(new ListEntities(json.optional(body, "type").orElse(null),
                    limit.isPresent() ? limit.getAsInt() : null, null))).entities(), json::entity);
        });
        methods.put("get_entity", body -> json.entity(await(longTerm.getEntity(json.uuid(body, "entity_id"), null))));
        methods.put("update_entity", body -> json.entity(await(longTerm.updateEntity(json.uuid(body, "entity_id"),
                new EntityUpdate(json.optional(body, "name").orElse(null),
                        json.optional(body, "description").orElse(null))))));
        methods.put("delete_entity", body -> {
            await(longTerm.deleteEntity(json.uuid(body, "entity_id")));
            return null;
        });
        methods.put("set_entity_feedback", body -> {
            var result = await(longTerm.setEntityFeedback(json.uuid(body, "entity_id"),
                    json.number(body, "user_score"), json.flag(body, "confirmed", false)));
            return json.object().put("id", result.id().toString()).put("updated", result.updated());
        });
        methods.put("get_entity_history", body -> json.history(await(longTerm.getEntityHistory(
                json.uuid(body, "entity_id"), null))));
        methods.put("merge_entities", body -> {
            var result = await(longTerm.mergeEntities(json.uuid(body, "source_id"), json.uuid(body, "target_id")));
            return json.object().put("source_id", result.sourceId().toString())
                    .put("target_id", result.targetId().toString()).put("status", result.status());
        });
        methods.put("get_entity_graph", body -> json.graph(await(longTerm.getEntityGraph(new GetEntityGraph(null)))));

        methods.put("record_step", body -> json.agentStep(await(reasoning.recordStep(
                json.uuid(body, "conversation_id"), new NewAgentStep(json.required(body, "reasoning"),
                        json.required(body, "action_taken"), json.optional(body, "result").orElse(null))))));
        methods.put("list_steps", body -> json.array(await(reasoning.listSteps(json.uuid(body, "conversation_id"))),
                json::agentStep));
        methods.put("explain_step", body -> json.explanation(await(reasoning.explainStep(json.uuid(body, "step_id")))));
        methods.put("get_trace_by_conversation", body -> json.conversationTrace(await(
                reasoning.getTraceByConversation(json.uuid(body, "conversation_id")))));
        methods.put("get_entity_provenance", body -> json.provenance(await(reasoning.getEntityProvenance(
                json.uuid(body, "entity_id")))));
        methods.put("cypher_query", body -> json.cypher(await(client.query().cypher(json.required(body, "cypher"),
                json.params(body)))));
    }

    BridgeMethod find(String name) { return methods.get(name); }

    static <T> T await(CompletableFuture<T> operation) {
        return MemoryClient.await(operation, TIMEOUT);
    }

    /** A Bridge Method, or an argument of one, that the Java client cannot carry. */
    static final class Gap extends RuntimeException {
        Gap(String reason) { super("client gap: " + reason); }
    }
}
