---
status: accepted
---

# Give an API key a lifetime, and the Lifecycle category

NAMS takes `expiresInMinutes`, 5 through 1440, when it creates an API key, and answers with the key's `expiresAt`; a key without one lives 90 days. An API key can no longer create a key that expires after it does: NAMS answers 400 `invalid_expires_in_minutes`, also when the request names no lifetime. An Admin API key that expires could therefore create no key through the client, which had no way to send one.

NAMS also has a third category, `lifecycle`: a key that creates, provisions and deletes workspaces, and creates Workspace API keys for those that it created, but holds no memory scope. A user token or an Admin API key can create one.

`NewApiKey` now ends with `Integer expiresInMinutes`; null sends none. On REST a lifetime outside 5 through 1440 throws `IllegalArgumentException` before `createApiKey` returns a future, as a depth outside NAMS's range does in `expandGraph`. The bridge fails the future with `NotSupportedException` whatever the lifetime, since [ADR 0034](0034-manage-api-keys-on-rest-only.md) has every key operation on REST only. `ApiKeyCategory` gains `LIFECYCLE`. Nothing has been published under `com.neo4jlabs:neo4j-nams`, so the four-argument constructor goes without deprecation, as in [ADR 0050](0050-scope-each-operation-to-one-user.md).

NAMS lets an Admin API key reveal only itself, and no API key rotate one. The client leaves both refusals to NAMS, whose 403 is a `ForbiddenException`: it cannot tell the kind of the credential that it sends.

The other five SDKs take the same lifetime and category, and refuse the same lifetimes with their validation error.

This amends ADR 0034.

## Considered options

- **A `Duration` in place of whole minutes.** NAMS counts whole minutes, so a duration of 90 seconds would have to be refused or rounded, and the other SDKs name the field as NAMS does.
- **Leave the range to NAMS**, whose 400 fails the future with `BadRequestException`. A NAMS release that does not know the field ignores it, so a lifetime of 0 would give a key of 90 days.
- **Leave `lifecycle` out of `ApiKeyCategory`.** The enum is the only way to name a category, so a caller could create such a key only in the console or outside the client.
