package com.neo4jlabs.nams.conformance;

import com.neo4jlabs.nams.MemoryClient;
import com.neo4jlabs.nams.conversation.Conversation;
import com.neo4jlabs.nams.conversation.ListConversations;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static java.nio.charset.StandardCharsets.UTF_8;

/**
 * Binds TCK Sessions to Conversations. A Session's Conversation UUID is derived
 * from its name, and the bridge transport sends that UUID as the session ID.
 * Used by the serial bridge executor.
 */
final class Sessions {
    private static final int PAGE_SIZE = 100;
    private static final int MAX_CLEAR_PAGES = 100;

    private final MemoryClient client;
    private final Map<UUID, String> names = new HashMap<>();

    Sessions(MemoryClient client) {
        this.client = client;
    }

    UUID bind(String name) {
        var id = UUID.nameUUIDFromBytes(("tck.session:" + name).getBytes(UTF_8));
        names.put(id, name);
        return id;
    }

    /** Lists the bridge's Conversations that belong to Sessions bound by this server, by Session name. */
    Map<String, Conversation> all(int limit) {
        var result = new LinkedHashMap<String, Conversation>();
        for (var conversation : BridgeMethods.await(
                client.listConversations(new ListConversations(limit)))) {
            var name = names.get(conversation.id());
            if (name != null) result.put(name, conversation);
        }
        return result;
    }

    void clear(String name) {
        BridgeMethods.await(client.deleteConversation(bind(name)));
    }

    /** Deletes every Conversation the client lists, a page at a time, until none is left. */
    void clearAll() {
        for (int page = 0; page < MAX_CLEAR_PAGES; page++) {
            var conversations = BridgeMethods.await(
                    client.listConversations(new ListConversations(PAGE_SIZE)));
            if (conversations.isEmpty()) {
                names.clear();
                return;
            }
            for (var conversation : conversations) {
                BridgeMethods.await(client.deleteConversation(conversation.id()));
            }
        }
        throw new IllegalStateException("clear_all_data still found sessions after " + MAX_CLEAR_PAGES + " pages");
    }
}
