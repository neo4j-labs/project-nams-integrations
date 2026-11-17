package com.neo4jlabs.nams.conversation;

import java.util.Map;

/** Message input with immutable string metadata; null metadata becomes an empty map. */
public record NewMessage(MessageRole role, String content, Map<String, String> metadata) {
    public NewMessage(MessageRole role, String content) {
        this(role, content, Map.of());
    }

    public NewMessage {
        metadata = metadata == null ? Map.of() : Map.copyOf(metadata);
    }

    /** Creates a {@link MessageRole#USER} message with no metadata. Performs no I/O. */
    public static NewMessage user(String content) {
        return new NewMessage(MessageRole.USER, content);
    }

    /** Creates a {@link MessageRole#ASSISTANT} message with no metadata. Performs no I/O. */
    public static NewMessage assistant(String content) {
        return new NewMessage(MessageRole.ASSISTANT, content);
    }
}
