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
