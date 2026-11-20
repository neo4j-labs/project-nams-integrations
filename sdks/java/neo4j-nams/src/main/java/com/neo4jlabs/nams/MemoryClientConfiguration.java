package com.neo4jlabs.nams;

import com.neo4jlabs.nams.http.HttpTransport;
import com.neo4jlabs.nams.http.internal.HttpTransports;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.regex.Pattern;
import org.springframework.web.client.RestClient;
import org.springframework.web.reactive.function.client.WebClient;

/**
 * Immutable settings for constructing a memory client.
 * Build with {@link #builder()}; environment settings are resolved and validated
 * by {@link Builder#build()}. Authentication with the hosted service takes a
 * Workspace API key, or an Admin API key with the workspace it acts on.
 */
public final class MemoryClientConfiguration {
    private static final String DEFAULT_BASE_URL = "https://memory.neo4jlabs.com/v1";
    private static final Pattern VERSION_SEGMENT = Pattern.compile("(.*/)?v\\d+(/.*)?");
    private final URI baseUrl;
    private final String apiKey;
    private final HttpTransport httpTransport;
    private final TransportMode transportMode;
    private final int maxRetries;
    private final Duration maxRetryWait;
    private final String workspaceId;
    private final TokenProvider tokenProvider;

    private MemoryClientConfiguration(
            URI baseUrl,
            String apiKey,
            HttpTransport httpTransport,
            TransportMode transportMode,
            int maxRetries,
            Duration maxRetryWait,
            String workspaceId,
            TokenProvider tokenProvider) {
        this.baseUrl = baseUrl;
        this.apiKey = apiKey;
        this.httpTransport = httpTransport;
        this.transportMode = transportMode;
        this.maxRetries = maxRetries;
        this.maxRetryWait = maxRetryWait;
        this.workspaceId = workspaceId;
        this.tokenProvider = tokenProvider;
    }

    /** Returns the service base URL: the REST root including its version path, or the bridge root. */
    public URI baseUrl() {
        return baseUrl;
    }

    /**
     * Returns the API key: the Workspace API key for the REST API, or the optional
     * bridge key, which is null when none is configured. It is also null for the REST API
     * when a {@link #tokenProvider()} supplies the token and no key is configured.
     */
    public String apiKey() {
        return apiKey;
    }

    /**
     * Returns the HTTP transport that carries memory requests: the one built
     * from the configured HTTP client, a custom transport, or the default JDK
     * transport.
     */
    public HttpTransport httpTransport() {
        return httpTransport;
    }

    /** Returns the resolved wire protocol: {@link TransportMode#REST} or {@link TransportMode#BRIDGE}. */
    public TransportMode transportMode() {
        return transportMode;
    }

    /**
     * Returns how many times the REST transport sends a request again after the service refused it before
     * acting, or after a GET or DELETE failed in the transport: 2 unless configured, and 0 for no retries.
     */
    public int maxRetries() {
        return maxRetries;
    }

    /**
     * Returns the longest {@code Retry-After} the REST transport waits for before sending a refused request
     * again: 120 seconds unless configured. A refusal asking for longer fails the operation at once.
     */
    public Duration maxRetryWait() {
        return maxRetryWait;
    }

    /**
     * Returns the workspace that an Admin API key acts on, or null when none is configured. The REST transport
     * sends it as the {@code X-Workspace-Id} header on every request but those that act on the account: those of
     * {@code auth()}, and the {@code workspace()} operations that create, list, leave or join a workspace; the bridge
     * transport sends none.
     */
    public String workspaceId() {
        return workspaceId;
    }

    /**
     * Returns the provider of the REST transport's bearer token, which replaces the API key on every REST request, or
     * null when none is configured.
     */
    public TokenProvider tokenProvider() {
        return tokenProvider;
    }

    /** Returns a new builder with no explicit overrides. */
    public static Builder builder() {
        return new Builder();
    }

    /** Fluent builder for client settings. */
    public static final class Builder {
        private String baseUrl;
        private int maxRetries = 2;
        private Duration maxRetryWait = Duration.ofMinutes(2);
        private String apiKey;
        private String workspaceId;
        private TokenProvider tokenProvider;
        private HttpTransport httpTransport;
        private TransportMode transportMode = TransportMode.AUTO;

        private Builder() {}

        /**
         * Overrides MEMORY_ENDPOINT with a REST URL including its version path, or
         * a bridge root URL.
         * Leading and trailing whitespace is trimmed when building; a trailing
         * slash is supported. Null is rejected immediately; blank values fail in build().
         *
         * @param baseUrl an absolute HTTP(S) URL with a host and no user info,
         *        query, or fragment
         * @return this builder
         * @throws NullPointerException if baseUrl is null
         */
        public Builder baseUrl(String baseUrl) {
            this.baseUrl = Objects.requireNonNull(baseUrl, "baseUrl");
            return this;
        }

        /**
         * Overrides MEMORY_API_KEY with a Workspace API key, or an Admin API key with {@link #workspaceId}.
         * Null is rejected immediately; blank values fail in build().
         *
         * @param apiKey the nonblank API key
         * @return this builder
         * @throws NullPointerException if apiKey is null
         */
        public Builder apiKey(String apiKey) {
            this.apiKey = Objects.requireNonNull(apiKey, "apiKey");
            return this;
        }

        /**
         * Overrides MEMORY_WORKSPACE_ID with the workspace that an Admin API key acts on. The REST transport sends
         * it as the {@code X-Workspace-Id} header on every request but those that act on the account: those of
         * {@code auth()}, and the {@code workspace()} operations that create, list, leave or join a workspace;
         * without one the service refuses an Admin key's workspace operations with 400. A Workspace API
         * key needs none, and the service refuses another workspace with 403. The bridge transport sends none.
         * Null is rejected immediately; blank values fail in build().
         *
         * @param workspaceId the nonblank workspace ID
         * @return this builder
         * @throws NullPointerException if workspaceId is null
         */
        public Builder workspaceId(String workspaceId) {
            this.workspaceId = Objects.requireNonNull(workspaceId, "workspaceId");
            return this;
        }

        /**
         * Supplies the REST transport's bearer token from {@code tokenProvider}, in place of the API key: a user token,
         * which the workspace operations that refuse API keys need. With a provider, the REST API needs no API key.
         * The bridge transport sends the API key.
         *
         * @param tokenProvider the provider, called before each REST request
         * @return this builder
         * @throws NullPointerException if tokenProvider is null
         */
        public Builder tokenProvider(TokenProvider tokenProvider) {
            this.tokenProvider = Objects.requireNonNull(tokenProvider, "tokenProvider");
            return this;
        }

        /**
         * Sends memory requests through a custom transport, for an HTTP client
         * without a built-in setter. The transport must follow the
         * {@link HttpTransport} contract and is never closed.
         * Replaces any HTTP client set earlier.
         *
         * @param httpTransport the application transport
         * @return this builder
         * @throws NullPointerException if httpTransport is null
         */
        public Builder httpTransport(HttpTransport httpTransport) {
            this.httpTransport = Objects.requireNonNull(httpTransport, "httpTransport");
            return this;
        }

        /**
         * Uses the supplied HTTP client as configured, including its executor,
         * proxy, timeouts, and TLS settings. The client is never closed.
         * Replaces any HTTP client set earlier.
         *
         * @param httpClient the application HTTP client
         * @return this builder
         * @throws NullPointerException if httpClient is null
         */
        public Builder jdkHttpClient(HttpClient httpClient) {
            this.httpTransport = HttpTransports.select(httpClient);
            return this;
        }

        /**
         * Uses an application-built Spring client. Its base URL and status
         * handlers do not apply to memory requests; everything else configured on
         * it does, including default headers, cookies, interceptors, observations,
         * timeouts, and TLS settings. Memory headers replace same-named headers.
         * Blocking exchanges run on executor; neither the client nor the executor
         * is closed. Requires Spring Framework 7.0 or later.
         * Replaces any HTTP client set earlier.
         *
         * @param restClient the application Spring client
         * @param executor the application executor for blocking exchanges
         * @return this builder
         * @throws NullPointerException if restClient or executor is null
         */
        public Builder restClient(RestClient restClient, Executor executor) {
            this.httpTransport = HttpTransports.select(restClient, executor);
            return this;
        }

        /**
         * Uses an application-built Spring reactive client without blocking. Its
         * base URL and status handlers do not apply to memory requests; everything
         * else configured on it does, including default headers, cookies, filters,
         * observations, and its in-memory buffer limit, which bounds response
         * size. Memory headers replace same-named headers. The client is never
         * closed. Requires Spring Framework 7.0 or later.
         * Replaces any HTTP client set earlier.
         *
         * @param webClient the application Spring reactive client
         * @return this builder
         * @throws NullPointerException if webClient is null
         */
        public Builder webClient(WebClient webClient) {
            this.httpTransport = HttpTransports.select(webClient);
            return this;
        }

        /**
         * Selects the wire protocol. {@link TransportMode#AUTO}, the default, selects
         * REST when the base URL path has a segment such as {@code v1}, and the bridge
         * otherwise. The bridge transport needs an explicit or environment base URL;
         * its API key is optional and sent as a bearer token when present.
         *
         * @param transportMode the protocol to use
         * @return this builder
         * @throws NullPointerException if transportMode is null
         */
        public Builder transportMode(TransportMode transportMode) {
            this.transportMode = Objects.requireNonNull(transportMode, "transportMode");
            return this;
        }

        /**
         * Sets how many times the REST transport sends a request again; 0 turns retry off.
         *
         * @param maxRetries the most retries of one operation, default 2
         * @return this builder
         * @throws IllegalArgumentException if maxRetries is negative
         */
        public Builder maxRetries(int maxRetries) {
            if (maxRetries < 0) {
                throw new IllegalArgumentException("maxRetries must not be negative");
            }
            this.maxRetries = maxRetries;
            return this;
        }

        /**
         * Sets the longest {@code Retry-After} the REST transport waits for before sending again.
         *
         * @param maxRetryWait the longest wait, default 120 seconds
         * @return this builder
         * @throws NullPointerException if maxRetryWait is null
         * @throws IllegalArgumentException if maxRetryWait is negative
         */
        public Builder maxRetryWait(Duration maxRetryWait) {
            Objects.requireNonNull(maxRetryWait, "maxRetryWait");
            if (maxRetryWait.isNegative()) {
                throw new IllegalArgumentException("maxRetryWait must not be negative");
            }
            this.maxRetryWait = maxRetryWait;
            return this;
        }

        /**
         * Resolves omitted settings from MEMORY_API_KEY, MEMORY_ENDPOINT, and MEMORY_WORKSPACE_ID and
         * validates them without creating a client or making a remote request.
         * An absent or blank environment base URL defaults to
         * https://memory.neo4jlabs.com/v1 and emits a WARNING through System.Logger,
         * except in explicit bridge mode, which needs a base URL.
         * The key is required for the REST API, unless a token provider is set, and optional for the
         * bridge. An absent or blank environment workspace ID means none.
         *
         * @return a new immutable configuration, independent of later builder changes
         * @throws IllegalArgumentException if an explicit key or workspace ID is blank, the REST API
         *         has neither a key nor a token provider, the bridge has no base URL, or the base URL is not an
         *         absolute HTTP(S) URL with a host and no user info, query, or fragment
         */
        public MemoryClientConfiguration build() {
            var resolvedUrl = baseUrl != null ? baseUrl : System.getenv("MEMORY_ENDPOINT");
            var defaultUrl = baseUrl == null && (resolvedUrl == null || resolvedUrl.isBlank());
            if (defaultUrl) {
                if (transportMode == TransportMode.BRIDGE) {
                    throw new IllegalArgumentException("baseUrl must be set for the bridge transport");
                }
                resolvedUrl = DEFAULT_BASE_URL;
            }
            URI url;
            try {
                url = URI.create(resolvedUrl.trim());
            } catch (IllegalArgumentException invalidUrl) {
                throw invalidBaseUrl();
            }
            if (url.getHost() == null
                    || !("https".equalsIgnoreCase(url.getScheme()) || "http".equalsIgnoreCase(url.getScheme()))
                    || url.getRawUserInfo() != null
                    || url.getRawQuery() != null
                    || url.getRawFragment() != null) {
                throw invalidBaseUrl();
            }
            var resolvedMode = transportMode == TransportMode.AUTO ? modeFor(url) : transportMode;
            var resolvedKey = apiKey != null ? apiKey : System.getenv("MEMORY_API_KEY");
            if (resolvedKey == null || resolvedKey.isBlank()) {
                if ((resolvedMode == TransportMode.REST && tokenProvider == null) || apiKey != null) {
                    throw new IllegalArgumentException("apiKey must not be blank");
                }
                resolvedKey = null;
            }
            var resolvedWorkspaceId = workspaceId != null ? workspaceId : System.getenv("MEMORY_WORKSPACE_ID");
            if (resolvedWorkspaceId != null && resolvedWorkspaceId.isBlank()) {
                if (workspaceId != null) {
                    throw new IllegalArgumentException("workspaceId must not be blank");
                }
                resolvedWorkspaceId = null;
            }
            if (defaultUrl) {
                logDefaultBaseUrl();
            }

            var resolvedHttpTransport =
                    httpTransport != null ? httpTransport : HttpTransports.select(HttpClient.newHttpClient());
            return new MemoryClientConfiguration(
                    url,
                    resolvedKey,
                    resolvedHttpTransport,
                    resolvedMode,
                    maxRetries,
                    maxRetryWait,
                    resolvedWorkspaceId,
                    tokenProvider);
        }

        private static TransportMode modeFor(URI url) {
            var path = url.getRawPath();
            return path != null && VERSION_SEGMENT.matcher(path).matches() ? TransportMode.REST : TransportMode.BRIDGE;
        }

        private static IllegalArgumentException invalidBaseUrl() {
            return new IllegalArgumentException(
                    "baseUrl must be an absolute HTTP(S) URL without user info, query, or fragment");
        }

        private static void logDefaultBaseUrl() {
            try {
                System.getLogger(MemoryClientConfiguration.class.getName())
                        .log(
                                System.Logger.Level.WARNING,
                                "MEMORY_ENDPOINT is absent or blank; using default base URL " + DEFAULT_BASE_URL);
            } catch (RuntimeException ignored) {
                // Logging has no effect on configuration validation.
            }
        }
    }
}
