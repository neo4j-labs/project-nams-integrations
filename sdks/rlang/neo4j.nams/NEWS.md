# neo4j.nams (development version)

## Breaking changes

* `mcp_tools()`, `mcp_dispatch()` and `register_memory_tools()` are removed.
  They gave an application's own LLM a copy of 12 memory tools, with inputs
  that differ from the hosted tools. Connect agents to the hosted NAMS MCP
  server at `https://memory.neo4jlabs.com/mcp` instead.
* REST: user data keeps its keys. The REST transport changed keys to
  camelCase on requests and to snake_case on responses, at every depth, and
  this included the caller's own data. A metadata key `source_app` was stored
  as `sourceApp`, and `traceId` was read back as `trace_id`. A Cypher param
  `user_id` was sent as `userId`, so a query that used `$user_id` failed. A
  row key `entityName` came back as `entity_name`, while `columns` still said
  `entityName`. The transport now sends and returns these as written: message
  and conversation metadata, entity and relationship properties, Cypher params
  and result rows, tool-call arguments and result, and trace metrics.
  Metadata comes back as NAMS stores it, so a key that an earlier version
  wrote as `source_app` now reads back as `sourceApp`, and a key stored as
  `traceId` reads back as `traceId`, not `trace_id`.
