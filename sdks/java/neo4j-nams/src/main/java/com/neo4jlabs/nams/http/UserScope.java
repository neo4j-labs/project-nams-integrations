package com.neo4jlabs.nams.http;

import java.util.HashMap;
import java.util.Map;

/** The user ID that an operation carries, checked before any request: a blank one would read as no user at all. */
final class UserScope {
    private UserScope() {}

    static String requireNotBlank(String userId) {
        if (userId != null && userId.isBlank()) {
            throw new IllegalArgumentException("userId must not be blank");
        }
        return userId;
    }

    /** The path with the user ID as its {@code userId} query parameter, when there is one. */
    static String path(String path, String userId) {
        if (userId == null) {
            return path;
        }
        return path + (path.contains("?") ? "&" : "?") + "userId={userId}";
    }

    /** The variables of {@link #path(String, String)}. */
    static Map<String, Object> variables(Map<String, Object> variables, String userId) {
        if (userId == null) {
            return variables;
        }
        var withUser = new HashMap<>(variables);
        withUser.put("userId", userId);
        return withUser;
    }

    static String notSupportedOnTheBridge(String operation) {
        return operation + " takes no user on the bridge transport: a user ID is REST only";
    }
}
