---
status: accepted
---

# Name the workspace of an Admin API key

> Amends [ADR 0023](0023-build-validated-client-configuration.md), which left an Admin key with an explicit workspace ID unsupported.

> Amended by [ADR 0052](0052-administer-workspaces-on-rest-only-with-a-user-token.md): the routes under `/users/me/`, and `POST /workspaces`, act on the caller too.

A Workspace API key is bound to one workspace. An Admin API key is account-wide, and the service reads the workspace that a request acts on from the `X-Workspace-Id` header; without it, the service refuses the request with 400 `workspace_id required`. The client had no setting for that header, so an application sent it only through a Spring client's default headers or its own `HttpTransport`.

`MemoryClientConfiguration.Builder.workspaceId(String)` names the workspace, and `MemoryClientConfiguration.workspaceId()` returns it, or null when none is configured. As with the key and the base URL, an omitted setting reads `MEMORY_WORKSPACE_ID` in `build()`; an absent or blank environment value means none, a null argument is rejected at once, and an explicit blank one fails `build()`. A configuration holds one workspace, so a client acts on one; another workspace needs another client.

The REST transport sends the workspace as `X-Workspace-Id` on every request but those under `/auth/`, the API-key operations and `refreshAccessToken`. Those act on the account: with the header, the service checks membership of that workspace and narrows an Admin key's scopes to the caller's role there, so key management fails with 403 for a role without `workspace:admin`. The TCK bridge protocol has no workspaces, so the bridge transport sends none. A Spring client's default `X-Workspace-Id` is replaced by the memory header when a workspace is configured, as every memory header replaces a same-named default.

`connect()` fails on a 400 as well as on 401, 403 and a 5xx, with `BadRequestException` carrying the service's code. It passed on a 400 before, so an Admin key without a workspace connected and the next operation failed. A Workspace key named with another workspace already fails `connect()` with `ForbiddenException`.

The TypeScript, Python, Go, C# and R clients send the same header on the same requests, and read the same environment variable. Their explicit empty workspace means none; Java keeps the rule of ADR 0023 that an explicit blank setting fails.
