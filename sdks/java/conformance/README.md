# Conformance server

The Java conformance server runs the TCK against the Java client. It serves the TCK HTTP bridge protocol and carries each Bridge Method through the client's bridge transport to the TCK reference bridge, `tck.bridge.reference_server`, as the other SDKs do. It translates between the bridge vocabulary and the client's domain and emulates nothing. See [ADR 0028](../docs/adr/0028-speak-the-tck-bridge-protocol-as-a-second-transport.md) and the [conformance glossary](GLOSSARY.md).

## Run the TCK locally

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

Then run Bronze, Silver and Gold from the TCK checkout:

```sh
uv run pytest -m "bronze or silver or gold" --bridge-url http://localhost:3002 -v
```

`MEMORY_ENDPOINT` is the URL of the reference bridge and is required. The server always uses the bridge transport, so a URL with a `/v1` segment does not switch it to REST. `MEMORY_API_KEY` is optional; when it is set, the client sends it as a bearer token. `TCK_BRIDGE_PORT` defaults to `3001`. The reference bridge reads `TCK_BRIDGE_PORT` too, so set it only for the Java server when both run on one machine.

## Sessions

The server binds each TCK Session to a Conversation whose UUID it derives from the Session name, and the bridge transport sends that UUID as the session ID. A trace's `session_id` goes back to the TCK as the bound Session name. `list_sessions` reports only the Sessions that the server has bound since it started. `clear_all_data` calls the client's `clearAllData()`, which posts `clear_all_data` to the reference bridge, and forgets the bound Sessions. `get_conversation` returns messages in insertion order and `null` timestamps, because the client's messages have no timestamp.

Give the reference bridge a database that only the Java server writes to. The client reads a session ID as a Conversation UUID, so one session from another client or from a direct TCK run, such as `tck-session-alpha`, makes `list_sessions` fail with `ResponseDecodingException` until `clear_all_data` empties the database.

## Bridge Methods

Every Bridge Method of the TCK protocol goes through the Java client: the short-term, long-term, reasoning, and Gold methods, and the Platinum methods that mirror the hosted API. The client posts each one to the reference bridge, which implements only the Bronze, Silver, and Gold methods, and not `get_similar_traces`, so a Platinum method answers HTTP 500 with the reference bridge's 404.

## Client Gaps

Message or conversation metadata with a value that is not a string answers HTTP 501 and names the Client Gap, because the client's metadata is string-only, as NAMS stores it. The TCK reports every HTTP error over the bridge as a failed scenario, so the two Bronze scenarios that write typed metadata fail, and the TCK Tests workflow deselects them. The client reads a value that is not a string as its JSON text, such as the similarity that the reference bridge adds to each search result's metadata as a number.

`add_relationship` passes its `properties` and `merge_duplicate_entities` its `canonical_name` through the client. A relationship's answer carries no properties, because the client's relationships have none. `delete_conversation` reaches the reference bridge as `clear_session`.

`record_tool_call` translates the `arguments` object and optional JSON `result` to the client's opaque input and output strings, and the bridge transport sends them back as JSON. `duration_ms` becomes a `Duration`; it must be a non-negative integer, and an omitted or null duration stays absent. All six statuses are supported, with `success` as the default, and `error` passes through. Malformed arguments receive HTTP 400.
