---
status: accepted
---

# Give a workspace a deadline

NAMS takes `deleteAfterMinutes`, 5 through 1440, when it creates a workspace, and deletes the workspace with its database and no snapshot once that time has passed. It answers with the deadline as `deleteAt`, which reading and listing workspaces return too. A Lifecycle API key must send one, so the client, which had no way to, could create no workspace with the key that [ADR 0062](0062-give-an-api-key-a-lifetime-and-the-lifecycle-category.md) lets it create.

`WorkspaceClient.create` now takes a `NewWorkspace`, a name and an `Integer deleteAfterMinutes`; null sends none. `create(String)` stays, as a default method for a workspace that stays. On REST a deadline outside 5 through 1440 throws `IllegalArgumentException` before `create` returns a future, as an API key's lifetime does, and both checks are one, in `LifetimeMinutes`. The bridge fails the future with `NotSupportedException` whatever the deadline, since [ADR 0052](0052-administer-workspaces-on-rest-only-with-a-user-token.md) has every workspace operation on REST only. `Workspace` ends with `Instant deleteAt`, null for a workspace that stays.

NAMS also lets API keys do more with a workspace than when ADR 0052 was written. A Lifecycle API key creates workspaces, and provisions and deletes those that it created. An Admin API key provisions every workspace that its user administers, and deletes those that it created and those with no creating key on record. NAMS counts a key rotated from another as the same key. The client leaves each refusal to NAMS, whose 403 is a `ForbiddenException`: it cannot tell the kind of the credential that it sends, nor which key created a workspace.

The other five SDKs take the same deadline, and refuse the same values with their validation error.

This amends ADR 0052.

## Considered options

- **`create(String, Integer)`.** A second optional value would need another overload, and the client's other creations with options take a record.
- **Leave the range to NAMS**, whose 400 fails the future with `BadRequestException`. A NAMS release that does not know the field ignores it, so a deadline of 0 would give a workspace that stays.
- **Require a deadline for a Lifecycle API key.** The client does not know the key's category, which NAMS keeps, and NAMS's 400 `invalid_delete_after_minutes` names the missing field.
