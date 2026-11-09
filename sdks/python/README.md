# neo4j-nams

Python client for the Neo4j Agent Memory Service. Speaks both the TCK bridge
protocol (POST `/{snake_case_method}`) and the hosted REST API at
`https://memory.neo4jlabs.com/v1` from a single API.

```bash
pip install neo4j-nams
# or
uv add neo4j-nams
```

## Usage

```python
import asyncio
from neo4j_nams import MemoryClient


async def main():
    async with MemoryClient(
        endpoint="https://memory.neo4jlabs.com/v1",
        api_key="nams_...",
    ) as client:
        conv = await client.short_term.create_conversation(user_id="alice")
        await client.short_term.add_message(conv.id, "user", "Hello!")
        ctx = await client.short_term.get_context(conv.id)


asyncio.run(main())
```

## Conformance testing

`conformance/server.py` serves the TCK bridge protocol and answers each request
by calling this client, so the TCK tests the client. It is not part of the
published package.

```bash
# Terminal 1, from sdks/python: start the server in front of an upstream bridge
MEMORY_ENDPOINT=http://localhost:3001 TCK_BRIDGE_PORT=3002 uv run python -m conformance.server

# Terminal 2, from an agent-memory-tck checkout: run the TCK against it
uv run pytest -m bronze --bridge-url http://localhost:3002 -v
```

| Variable | Meaning |
|---|---|
| `MEMORY_ENDPOINT` | Required. The upstream the client calls: a bridge such as the TCK reference bridge, or a REST endpoint ending in `/v1`. |
| `MEMORY_API_KEY` | Optional. The bearer key the client sends upstream. |
| `TCK_BRIDGE_PORT` | The port the server listens on. Default 3001. |

The server replies 404 to an unknown method, 400 to a body that is not a JSON
object or lacks a required parameter, 501 when the client's transport does not
support the method, and 500 when the client raises any other error. The
`python-conformance` job in `.github/workflows/tck-tests.yml` runs TCK Bronze
through the server against the TCK reference bridge.

Distinct from the `neo4j-agent-memory` PyPI package (which is the reference
*adapter* used by the TCK). Use this client for production apps; use the
adapter inside the TCK reference adapter.
