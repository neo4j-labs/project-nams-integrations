package com.neo4jlabs.nams.entity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class EntitySearchTest {
    private static final UUID ID = UUID.fromString("2bdc3216-d03b-44ca-a335-6dfad86390d8");

    @ParameterizedTest
    @ValueSource(strings = {"", "  "})
    void aBlankUserIsRefused(String userId) {
        assertThatThrownBy(() -> new EntitySearch("alice", null, 10, userId))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("userId must not be blank");
        assertThatThrownBy(() -> new NewEntity("Alice", "person", null, userId))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("userId must not be blank");
        assertThatThrownBy(() -> new ListEntities(null, null, userId))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("userId must not be blank");
        assertThatThrownBy(() -> new EntityLookup("Alice", null, userId))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("userId must not be blank");
        assertThatThrownBy(() -> new NewRelationship(ID, ID, "KNOWS", null, null, userId))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("userId must not be blank");
        assertThatThrownBy(() -> new GraphExpansion(ID.toString(), null, null, userId))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("userId must not be blank");
    }

    @Test
    void aSharedEntityHasNoUser() {
        var entity = new Entity(ID, "Apollo", "project", null);

        assertThat(entity.userId()).isNull();
        assertThat(entity.getUserId()).isEmpty();
    }

    @Test
    void keepsEntityTypesOpenAndDescriptionsOptional() {
        var entity = new Entity(ID, "Apollo", "future-type", (String) null);

        assertThat(Entity.class.isRecord()).isTrue();
        assertThat(entity.type()).isEqualTo("future-type");
        assertThat(entity.description()).isNull();
        assertThat(entity.getDescription()).isEmpty();
    }

    @Test
    void entitiesCompareByUuid() {
        var first = new Entity(ID, "Apollo", "project", "first");
        var second = new Entity(ID, "Renamed", "custom", (String) null);

        assertThat(first).isEqualTo(second);
        assertThat(first.hashCode()).isEqualTo(second.hashCode());
    }
}
