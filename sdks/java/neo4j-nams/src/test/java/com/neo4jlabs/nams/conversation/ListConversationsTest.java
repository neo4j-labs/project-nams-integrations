package com.neo4jlabs.nams.conversation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.neo4jlabs.nams.reasoning.ListTraces;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ListConversationsTest {
    @Test
    void nullUserIdIsAbsent() {
        var request = new ListConversations(25, null);
        assertThat(request.userId()).isNull();
        assertThat(request.getUserId()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "  "})
    void blankUserIdIsRefused(String userId) {
        assertThatThrownBy(() -> new ListConversations(25, userId))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("userId must not be blank");
        assertThatThrownBy(() -> new MessageSearch("hotels", null, 10, null, userId))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("userId must not be blank");
        assertThatThrownBy(() -> new ListTraces(null, null, null, userId))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("userId must not be blank");
    }

    @Test
    void userIdIsTrimmed() {
        var request = new ListConversations(25, " alice ");
        assertThat(request.userId()).isEqualTo("alice");
        assertThat(request.getUserId()).contains("alice");
    }

    @Test
    void limitOnlyConstructorHasNoUser() {
        var request = new ListConversations(25, null);
        assertThat(request.limit()).isEqualTo(25);
        assertThat(request.getUserId()).isEmpty();
    }
}
