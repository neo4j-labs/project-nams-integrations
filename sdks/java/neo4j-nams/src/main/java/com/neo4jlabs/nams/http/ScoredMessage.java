package com.neo4jlabs.nams.http;

import com.neo4jlabs.nams.conversation.Message;
import com.neo4jlabs.nams.conversation.MessageRole;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/** A message search result with its score, which both transports may send. */
record ScoredMessage(UUID id, MessageRole role, String content, Map<String, String> metadata, Double score) {
    /** The results at or above the threshold, in their order; a result without a score is kept. */
    static List<Message> atOrAbove(Double threshold, List<ScoredMessage> results) {
        return results.stream()
                .map(result -> Objects.requireNonNull(result, "message"))
                .filter(result -> threshold == null || result.score() == null || result.score() >= threshold)
                .map(result -> new Message(result.id(), result.role(), result.content(), result.metadata()))
                .toList();
    }
}
