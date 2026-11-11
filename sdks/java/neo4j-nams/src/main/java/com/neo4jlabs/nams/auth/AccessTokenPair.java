package com.neo4jlabs.nams.auth;

import java.util.Optional;

/**
 * A fresh access token and the refresh token that replaces the one used.
 * {@link #toString()} never includes either token.
 *
 * @param accessToken the access token
 * @param refreshToken the next refresh token
 * @param expiresIn the access token's lifetime in seconds, or null when the response has none
 */
public record AccessTokenPair(String accessToken, String refreshToken, Long expiresIn) {
    public Optional<Long> getExpiresIn() {
        return Optional.ofNullable(expiresIn);
    }

    @Override
    public String toString() {
        return "AccessTokenPair[accessToken=***, refreshToken=***, expiresIn=" + expiresIn + "]";
    }
}
