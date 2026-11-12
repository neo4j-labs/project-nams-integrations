# Changelog

All notable changes to the Go module
`github.com/neo4j-labs/project-nams-integrations/sdks/go` are documented in
this file. The format is based on
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/) and this project
follows [Semantic Versioning](https://semver.org).

## [Unreleased]

### Breaking

- **The MCP handler is removed.** `Client.MCPHandler`, `MCPTools`,
  `MCPDispatch` and `MCPToolDefinition` gave an application's own LLM a copy
  of 12 memory tools, with inputs that differ from the hosted tools. Connect
  agents to the hosted NAMS MCP server at `https://memory.neo4jlabs.com/mcp`
  instead.
- **REST: user data keeps its keys.** The REST transport changed keys to
  camelCase on requests and to snake_case on responses, at every depth, and
  this included the caller's own data. A metadata key `source_app` was stored
  as `sourceApp`, and `traceId` was read back as `trace_id`. A Cypher param
  `user_id` was sent as `userId`, so a query that used `$user_id` failed. A
  row key `entityName` came back as `entity_name`, while `Columns` still said
  `entityName`. The transport now sends and returns these as written: message
  and conversation metadata, entity and relationship properties, Cypher params
  and result rows, tool-call arguments and result, and trace metrics.
  Metadata comes back as NAMS stores it, so a key that an earlier version
  wrote as `source_app` now reads back as `sourceApp`, and a key stored as
  `traceId` reads back as `traceId`, not `trace_id`.
