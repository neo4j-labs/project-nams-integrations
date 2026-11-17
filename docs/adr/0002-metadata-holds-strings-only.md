---
status: accepted
---

# Metadata holds strings only

NAMS stores the metadata of a conversation and of a message as a map of
strings, and answers 400 to a request with any other value. The SDKs typed
metadata as a map of any value, so a number, a boolean or a nested value
failed on REST, and the Python LangGraph saver, which writes
`checkpoint: True`, failed on every write. The TCK, which this repository does
not change, expects typed values to round-trip through the bridge: two Bronze
scenarios write `42`, `99` and `True`, and the reference bridge adds a search's
similarity to each result's metadata as a number.

## Decision

- **The public metadata type holds strings only, in all six SDKs:**
  TypeScript `Record<string, string>`, Go `nams.Metadata`
  (`map[string]string`), Python `dict[str, str]`, C#
  `Dictionary<string, string>`, Java `Map<String, String>`, and in R a named
  list of single strings.
- **A value that is not a string is refused before any request, on both
  transports**, with the SDK's validation error, where the type system does
  not refuse it first (TypeScript for JavaScript callers, Python and R). The
  message is `<method>: metadata "<key>" must be a string`. In TypeScript an
  `undefined` value is left out, as JSON leaves it out.
- **A value that is not a string is read as its JSON text**: `0.87` as
  `"0.87"`, `true` as `"true"`, `{"a":1}` as `'{"a":1}'`. NAMS never sends
  one; the reference bridge does.
- **The conformance servers refuse typed metadata**, so the TCK scenarios
  `test_add_message_nested_metadata` and
  `test_get_conversation_preserves_metadata` fail in every SDK. The TCK Tests
  workflow deselects them, and the TypeScript copy of the Bronze scenarios
  expects the refusal.
- **An integration whose framework hands it typed metadata converts it.** The
  LangGraph saver writes `checkpoint: "true"`, and each other LangGraph
  metadata value as its JSON text. The Mastra adapter takes string metadata,
  as the client does.

## Considered options

- **Convert a value that is not a string to its JSON text before sending.** A
  value would come back as a different type from the one written, and the
  caller would not learn that until it read the value back.
- **Keep typed values on the bridge transport, and refuse them only on REST.**
  The TCK would stay green, but the public type would have to accept any
  value, so a NAMS caller would get no compile-time check in TypeScript, Go,
  C# and Java, and Java would have to widen its `Map<String, String>`.
