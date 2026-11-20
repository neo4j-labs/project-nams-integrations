# Represent an optional conversation user explicitly

> Superseded in part by [ADR 0012](0012-store-nullable-domain-state-directly.md): `CreateConversation` now stores a nullable `String`, while the live `Conversation.userId()` method still returns `Optional<String>`.

> Amended by [ADR 0050](0050-scope-each-operation-to-one-user.md): `CreateConversation` has no constructor without a user; a caller passes null for a Conversation of no user.

`CreateConversation` and the live `Conversation` expose their optional user association as `Optional<String>` rather than a nullable string. Convenience constructors support creation with or without a known user, normalize null or blank input to absence, and the internal REST mapping omits an absent `userId` property; no user-update operation is exposed because the hosted API has no such route.
