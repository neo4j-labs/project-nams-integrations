# Conformance server

The Java conformance server runs the TCK against the Java client. It serves the TCK HTTP bridge protocol and carries each Bridge Method through the client's bridge transport to the TCK reference bridge, `tck.bridge.reference_server`, as the other SDKs do. It translates between the bridge vocabulary and the client's domain and emulates nothing. See [ADR 0028](../docs/adr/0028-speak-the-tck-bridge-protocol-as-a-second-transport.md) and the [conformance glossary](GLOSSARY.md).

## Run Bronze locally

You need Java 17, Maven, [uv](https://docs.astral.sh/uv/), a checkout of `neo4j-labs/agent-memory-tck` at the commit in [`.github/tck-ref`](../../../.github/tck-ref), and a Neo4j 5 database with APOC for the reference bridge.

In the TCK checkout, start the reference bridge on port 3001:

```sh
uv sync --extra reference --extra bridge
NEO4J_URI=bolt://localhost:7687 NEO4J_USERNAME=neo4j NEO4J_PASSWORD=<password> \
  uv run python -m tck.bridge.reference_server
```

From the root of this repository, start the Java server on port 3002:

```sh
MEMORY_ENDPOINT=http://localhost:3001 TCK_BRIDGE_PORT=3002 \
  mvn -f sdks/java/pom.xml -q -pl conformance -am compile exec:java
```

Then run Bronze from the TCK checkout:

```sh
uv run pytest -m bronze --bridge-url http://localhost:3002 -v
```

`MEMORY_ENDPOINT` is the URL of the reference bridge and is required. The server always uses the bridge transport, so a URL with a `/v1` segment does not switch it to REST. `MEMORY_API_KEY` is optional; when it is set, the client sends it as a bearer token. `TCK_BRIDGE_PORT` defaults to `3001`. The reference bridge reads `TCK_BRIDGE_PORT` too, so set it only for the Java server when both run on one machine.

## Sessions

The server binds each TCK Session to a Conversation whose UUID it derives from the Session name, and the bridge transport sends that UUID as the session ID. `list_sessions` reports only the Sessions that the server has bound since it started. `clear_all_data` deletes every Conversation that the client can list. `get_conversation` returns messages in insertion order and `null` timestamps, because the client's messages have no timestamp.

Give the reference bridge a database that only the Java server writes to. The client reads a session ID as a Conversation UUID, so one session from another client or from a direct TCK run, such as `tck-session-alpha`, makes `listConversations` fail with `ResponseDecodingException`, and `clear_all_data` then fails before every scenario. Empty the database to recover.

## Client Gaps

A Bridge Method that the Java client cannot carry yet answers HTTP 501 and names the Client Gap:

- `search_messages`, `delete_message`, `add_entity`, `add_preference`, `add_fact`, `search_preferences`, `get_entity_by_name`, and `get_related_entities`;
- the Trace lifecycle: `start_trace`, `add_step`, `complete_trace`, `get_trace_with_steps`, `list_traces`, and `get_tool_stats`;
- message metadata with a value that is not a string, because the client's metadata is string-only;
- a tool call with a non-null `error`, because the client's tool calls have no error field.

The TCK reports every HTTP error over the bridge as a failed scenario, so the Bronze scenarios that need one of these fail. Gold and Platinum Bridge Methods are outside this server's scope and answer HTTP 404.

`record_tool_call` translates the `arguments` object and optional JSON `result` to the client's opaque input and output strings, and the bridge transport sends them back as JSON. `duration_ms` becomes a `Duration`; it must be a non-negative integer, and an omitted or null duration stays absent. All six statuses are supported, with `success` as the default. Malformed arguments receive HTTP 400.
