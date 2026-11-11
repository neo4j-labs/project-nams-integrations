package com.neo4jlabs.nams.conformance;

import com.neo4jlabs.nams.conversation.Conversation;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

class SessionsTest {
    private final FakeMemoryClient client = new FakeMemoryClient();
    private final Sessions sessions = new Sessions(client);

    @Test
    void clearAllGivesUpWhenDeletionsDoNotTakeEffect() {
        client.conversations.add(new Conversation(client, UUID.randomUUID(), null));
        client.deletionsIgnored = true;

        assertThatIllegalStateException().isThrownBy(sessions::clearAll)
                .withMessage("clear_all_data still found sessions after 100 pages");
    }
}
