/**
 * HTTP Bridge Conformance Server for the TypeScript client.
 *
 * Implements the TCK HTTP bridge protocol so the Python TCK suite can validate
 * the TypeScript client end-to-end.
 *
 * Routes are POST /{snake_case_method}; bodies are snake_case JSON. The server
 * forwards each call to the upstream `MemoryClient` (configured via
 * `MEMORY_ENDPOINT` — set this to your bridge endpoint or to
 * `https://memory.neo4jlabs.com/v1` for hosted-mode conformance runs).
 *
 * Usage:
 *   # Against the TCK reference bridge on port 3001:
 *   MEMORY_ENDPOINT=http://localhost:3001 TCK_BRIDGE_PORT=3002 npx tsx conformance/server.ts
 *   # Against hosted NAMS:
 *   MEMORY_ENDPOINT=https://memory.neo4jlabs.com/v1 \
 *     MEMORY_API_KEY=nams_... TCK_BRIDGE_PORT=3002 npx tsx conformance/server.ts
 *   # Then from the TCK repo:
 *   pytest -m bronze --bridge-url http://localhost:3002
 */

import { MemoryClient } from "../src/client.js";
import { createBridgeServer } from "./bridge-server.js";

const PORT = parseInt(process.env["TCK_BRIDGE_PORT"] ?? "3001", 10);
const UPSTREAM = process.env["MEMORY_ENDPOINT"] ?? process.env["NEO4J_URI"] ?? "";
const API_KEY = process.env["MEMORY_API_KEY"];

if (!UPSTREAM) {
  console.error(
    "Set MEMORY_ENDPOINT (hosted service URL or bridge endpoint) or NEO4J_URI env var.",
  );
  process.exit(1);
}

const client = new MemoryClient({ endpoint: UPSTREAM, apiKey: API_KEY });

createBridgeServer(client).listen(PORT, () => {
  console.log(`TypeScript conformance server running on http://localhost:${PORT}`);
  console.log(`Upstream: ${UPSTREAM}`);
  console.log("Press Ctrl+C to stop");
});
