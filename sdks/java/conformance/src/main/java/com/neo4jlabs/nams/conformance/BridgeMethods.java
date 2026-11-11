package com.neo4jlabs.nams.conformance;

import com.neo4jlabs.nams.MemoryClient;
import com.neo4jlabs.nams.conversation.NewMessage;
import com.neo4jlabs.nams.entity.EntitySearch;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

final class BridgeMethods {
    static final Duration TIMEOUT = Duration.ofSeconds(20);
    private final Map<String, BridgeMethod> methods = new HashMap<>();

    BridgeMethods(MemoryClient client, BridgeJson json) {
        var sessions = new Sessions(client);
        methods.put("setup", body -> json.object().put("ok", true).put("protocol_version", "0.2.0"));
        methods.put("teardown", body -> null);
        methods.put("add_message", body -> {
            var session = json.required(body, "session_id");
            var message = new NewMessage(json.role(body), json.required(body, "content"), json.metadata(body));
            return json.message(await(client.addMessage(sessions.bind(session), message)));
        });
        methods.put("get_conversation", body -> {
            var session = json.required(body, "session_id");
            var limit = json.limit(body);
            var id = sessions.bind(session);
            var conversation = await(client.getConversation(id));
            var messages = new ArrayList<>(await(limit.isPresent()
                    ? client.messages(id, limit.getAsInt()) : client.messages(id)));
            Collections.reverse(messages);
            return json.conversation(session, conversation, messages);
        });
        methods.put("list_sessions", body -> {
            var result = json.array();
            sessions.all(json.limit(body, 100)).forEach((name, conversation) ->
                    result.add(json.session(name, conversation)));
            return result;
        });
        methods.put("clear_all_data", body -> {
            sessions.clearAll();
            return null;
        });
        methods.put("clear_session", body -> {
            sessions.clear(json.required(body, "session_id"));
            return null;
        });
        methods.put("record_tool_call", body -> {
            var stepId = json.uuid(body, "step_id");
            var call = json.newToolCall(body);
            return json.toolCall(await(client.recordToolCall(stepId, call)));
        });
        methods.put("search_entities", body -> {
            var search = new EntitySearch(json.required(body, "query"), json.limit(body, 10));
            var result = json.array();
            await(client.searchEntities(search)).forEach(entity -> result.add(json.entity(entity)));
            return result;
        });
        for (var name : List.of("search_messages", "delete_message", "add_entity", "add_preference", "add_fact",
                "search_preferences", "get_entity_by_name", "get_related_entities", "start_trace", "add_step",
                "complete_trace", "get_trace_with_steps", "list_traces", "get_tool_stats")) {
            methods.put(name, body -> { throw new Gap(name + " is not yet supported by the Java client"); });
        }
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
