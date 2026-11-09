# Changelog

All notable changes to the `Neo4j.Nams` NuGet package are documented in this
file. The format is based on
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/) and this project
follows [Semantic Versioning](https://semver.org).

## [Unreleased]

### Breaking

- **The `Neo4j.Nams.Mcp` namespace is removed.** `McpHandler` and
  `McpToolDefinition` gave an application's own LLM a copy of 12 memory tools,
  with inputs that differ from the hosted tools. Connect agents to the hosted
  NAMS MCP server at `https://memory.neo4jlabs.com/mcp` instead.
