package com.neo4jlabs.nams.conversation;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Entity extraction for the Messages of a Conversation.
 *
 * @param messages an immutable list of the Conversation's Messages, oldest first
 * @param summary an immutable map from each state that at least one Message has, as the service names it, to the
 *     number of Messages in it, in service order
 */
public record ExtractionStatus(List<MessageExtractionStatus> messages, Map<String, Long> summary) {
    public ExtractionStatus {
        messages = messages == null ? List.of() : List.copyOf(messages);
        summary = summary == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(summary));
    }
}
