package com.neo4jlabs.nams.conformance;

import com.neo4jlabs.nams.MemoryClient;
import com.neo4jlabs.nams.conversation.SessionInfo;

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

    /** The name of the Session bound to a Conversation, or the Conversation's UUID when none is. */
    String name(UUID id) {
        return names.getOrDefault(id, id.toString());
    }

    /** Lists the bridge's Sessions that this server bound, by Session name. */
    Map<String, SessionInfo> all(int limit) {
        var result = new LinkedHashMap<String, SessionInfo>();
        for (var session : BridgeMethods.await(client.shortTerm().listSessions(limit))) {
            var name = names.get(session.sessionId());
            if (name != null) result.put(name, session);
        }
        return result;
    }

    void forgetAll() {
        names.clear();
    }
}
