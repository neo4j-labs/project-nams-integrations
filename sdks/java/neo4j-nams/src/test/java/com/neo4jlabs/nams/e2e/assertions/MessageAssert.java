package com.neo4jlabs.nams.e2e.assertions;

import com.neo4jlabs.nams.conversation.Message;
import com.neo4jlabs.nams.conversation.MessageRole;
import java.util.Objects;
import org.assertj.core.api.AbstractAssert;

public final class MessageAssert extends AbstractAssert<MessageAssert, Message> {
    private MessageAssert(Message actual) {
        super(actual, MessageAssert.class);
    }

    public static MessageAssert assertThat(Message actual) {
        return new MessageAssert(actual);
    }

    public MessageAssert hasId() {
        isNotNull();
        if (actual.id() == null) {
            failWithMessage("Expected message to have an id");
        }
        return this;
    }

    public MessageAssert hasRole(MessageRole expected) {
        isNotNull();
        if (actual.role() != expected) {
            failWithMessage("Expected message role <%s> but was <%s>", expected, actual.role());
        }
        return this;
    }

    public MessageAssert hasContent(String expected) {
        isNotNull();
        if (!Objects.equals(actual.content(), expected)) {
            failWithMessage("Expected message content <%s> but was <%s>", expected, actual.content());
        }
        return this;
    }
}
