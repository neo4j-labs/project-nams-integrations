---
status: accepted
---

# Build validated client configuration

> Amended by [ADR 0024](0024-reuse-application-http-clients.md): the builder
> also accepts an application HTTP client through `jdkHttpClient`,
> `restClient`, `webClient`, or `langChain4jHttpClient`, or a custom transport through
> `httpTransport`. The last setter called wins.
> The built configuration holds a reference to that client and does not
> copy it; the other settings are still immutable.
>
> Amended by [ADR 0028](0028-speak-the-tck-bridge-protocol-as-a-second-transport.md):
> `transportMode` selects REST or the TCK bridge protocol. The key is optional
> on the bridge, and an explicit bridge mode needs a base URL.
>
> Amended by [ADR 0031](0031-send-put-through-the-transport-seam.md): the
> `langChain4jHttpClient` setter is removed.
>
> Amended by [ADR 0046](0046-name-the-workspace-of-an-admin-api-key.md):
> `workspaceId`, or `MEMORY_WORKSPACE_ID`, names the workspace of an Admin
> key, which the REST transport sends as `X-Workspace-Id`.
>
> Amended by [ADR 0052](0052-administer-workspaces-on-rest-only-with-a-user-token.md):
> `tokenProvider` supplies the REST transport's bearer token in place of the
> API key, and with one the REST API needs no API key.

MemoryClient exposes only create() and create(MemoryClientConfiguration); applications supply immutable settings built with MemoryClientConfiguration.builder() rather than key-only or URL/key factory arguments. The no-argument factory builds an empty configuration builder, keeping environment resolution and validation in build() so callers can validate settings before selecting the default HTTP adapter. Omitted settings read MEMORY_API_KEY and MEMORY_ENDPOINT at build time; the key is required, and an absent or blank environment URL uses https://memory.neo4jlabs.com/v1. Explicit settings override the environment. Setters reject null immediately using Objects.requireNonNull, so a null field unambiguously means no override and needs no separate set flag. Explicit blank values fail validation in build() rather than silently changing their source. Each successful build that selects the default URL emits a WARNING identifying MEMORY_ENDPOINT and the default URL through org.neo4j.agentmemory.MemoryClientConfiguration.

Base URLs are trimmed, absolute HTTP(S) URLs with a host, and cannot contain user info, query parameters, or fragments. A trailing slash is supported when joining operation paths. The immutable configuration uses a final class with a private constructor instead of a record so validation cannot be bypassed and generated text does not expose the API key. Authentication continues to require a Workspace API key; an Admin key with an explicit workspace ID remains unsupported.

Initialization logs the configured baseUrl at INFO to identify the selected service before any remote request. The configuration fallback warning and initialization event deliberately refine ADR 0021's URL exclusion: operation events continue to exclude URLs, and all events continue to exclude credentials and payloads. URL validation rejects credential-bearing user info and query parameters; client construction still verifies neither reachability nor authentication. Logging remains application-owned as established by ADR 0019.
