package com.neo4jlabs.nams.entity;

import java.time.Instant;
import java.util.Optional;

/**
 * Entity listing input; an absent value is not sent, so the service chooses. With a user ID, only that user's
 * Entities are listed, so shared Entities are left out. All but the type and the limit are REST only: on the bridge
 * each fails the future with {@link com.neo4jlabs.nams.exception.NotSupportedException} without a request.
 * A blank user ID throws {@link IllegalArgumentException} with the message {@code userId must not be blank}.
 *
 * @param type the type to list, or null for every type
 * @param limit the maximum number of Entities, or null for the service default
 * @param userId the user whose Entities to list, or null for every user's and the shared ones
 * @param sort the field to order by, or null for the service's default, {@link EntitySort#UPDATED_AT}; the service
 *     lists only the Entities that have a value for it
 * @param order the direction of the order, or null for the service's default, {@link SortOrder#DESC}
 * @param cursor the {@link EntityPage#nextCursor()} of the previous page, read with the same sort, order and
 *     filters, or null for the first page
 * @param from the earliest creation time to list, inclusive, or null for none
 * @param to the latest creation time to list, inclusive, or null for none
 */
public record ListEntities(
        String type,
        Integer limit,
        String userId,
        EntitySort sort,
        SortOrder order,
        String cursor,
        Instant from,
        Instant to) {
    public ListEntities {
        UserIds.requireNotBlank(userId);
    }

    public ListEntities(String type, Integer limit, String userId) {
        this(type, limit, userId, null, null, null, null, null);
    }

    public Optional<String> getType() {
        return Optional.ofNullable(type);
    }

    public Optional<Integer> getLimit() {
        return Optional.ofNullable(limit);
    }

    public Optional<String> getUserId() {
        return Optional.ofNullable(userId);
    }

    public Optional<EntitySort> getSort() {
        return Optional.ofNullable(sort);
    }

    public Optional<SortOrder> getOrder() {
        return Optional.ofNullable(order);
    }

    public Optional<String> getCursor() {
        return Optional.ofNullable(cursor);
    }

    public Optional<Instant> getFrom() {
        return Optional.ofNullable(from);
    }

    public Optional<Instant> getTo() {
        return Optional.ofNullable(to);
    }
}
