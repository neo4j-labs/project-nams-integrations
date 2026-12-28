---
status: accepted
---

# Manage API keys on REST only, as NAMS models them

> Amended by [ADR 0062](0062-give-an-api-key-a-lifetime-and-the-lifecycle-category.md): `NewApiKey` has a lifetime, the category can be `lifecycle`, and only a user token can rotate a key or reveal another one.

NAMS creates a key from a label, a category, `workspace` or `admin`, a workspace ID that a workspace key needs and an admin key must not have, and `allowProvision`, which only a workspace key takes. It sets the scopes itself, and returns them as one comma-separated string. It takes no workspace filter when it lists keys, and none when it reveals one. The key routes accept a user token or an admin key, and answer a workspace key or an MCP OAuth token with 403.

`NewApiKey` is a label, an `ApiKeyCategory`, a workspace ID and `allowProvision`; the category is required, and the client sends it as given, with no default: the six SDKs take it the same way. `listApiKeys()` and `revealApiKey(keyId)` take no workspace ID, and `rotateApiKey(keyId)` mints a key with the label and scopes of `keyId` and revokes `keyId`. `ApiKey` keeps its scopes as an immutable list, split from the string that NAMS sends, and gains the key's `category` and `revokedAt`.

The TCK bridge protocol has no API-key method and no token refresh method, so the five key operations and `refreshAccessToken` complete their future with `NotSupportedException` on the bridge transport before any request, as `deleteUserMemory` does. The TCK reference bridge answers `refresh_access_token` with HTTP 404.

This amends [ADR 0029](0029-group-operations-into-the-namespaces-of-the-other-sdks.md), under which every operation but `deleteUserMemory` posted its Bridge Method.
