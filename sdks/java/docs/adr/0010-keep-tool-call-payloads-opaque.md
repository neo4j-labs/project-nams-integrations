# Keep tool-call payloads opaque

> Amended by [ADR 0028](0028-speak-the-tck-bridge-protocol-as-a-second-transport.md): the bridge protocol carries tool-call arguments and results as JSON, so on the bridge transport the input must be a JSON object and the output JSON, and the returned payloads are the bridge's JSON, re-encoded. REST keeps payloads opaque.

> Refined by [ADR 0012](0012-store-nullable-domain-state-directly.md): opaque tool-call output remains a `String`, but nullable state is stored directly and exposed through a separate `Optional` view.

The Java client represents tool-call input as a `String` and optional output as an `Optional<String>`, preserving the exact payload supplied by agent frameworks without parsing or validating it as JSON. Spring AI exposes both assistant tool arguments and tool response data as strings, and callers using other frameworks can supply JSON text or plain text without introducing JSON-tree types into the public domain model.
