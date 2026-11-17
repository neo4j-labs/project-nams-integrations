# Adding a method to the Python SDK

How a Python method reaches its REST operation through the route table, and the
steps to add one, with an example: read it before you add or change a method
that the REST transport sends.

Paths are from `sdks/python`.

## Routes

A route in `ROUTES` (`neo4j_nams/_routes.py`) is `NOOP` (sends nothing),
`UNSUPPORTED` (the REST transport raises `NotSupportedError`), or a
`Route(method, path, path_params=, query=, body=, result=)`, with `path` below
`/v1` and the pinned spec's placeholders. A field map is a dict
`{"sdk_name": "namsName"}`, with the NAMS name as the pinned spec spells it.
`("namsName", map)` maps a nested object, or each object of a list, and
`list_of(key, map)` reads the list of an envelope. A route that reshapes uses
a function: `get_conversation` reverses the page (`_conversation_messages`).

## Steps

1. Add the method's `Case` to `CASES` in `tests/contract/test_contract.py`,
   keyed as the coverage manifest names it: `call`, `maps`, and `sent` for a
   body that carries user data.
2. Add its route to `ROUTES`.
3. Add the namespace method in `neo4j_nams/client.py`:
   `await self._t.request("<bridge_method>", params)`, then a `parse_…`
   function from `neo4j_nams/_parse.py`. Add new types to
   `neo4j_nams/types.py` and export them from `neo4j_nams/__init__.py`.
4. Bridge transport: a REST-only method raises `NotSupportedError` in
   `BridgeTransport.request`, before any request.
5. Add a changelog entry.

## Example: `short_term.create_conversation`

The contract test case:

```python
"short_term.create_conversation": Case(
    call=lambda c: c.short_term.create_conversation(
        user_id="alice", metadata=SENT_METADATA
    ),
    sent=lambda body: _has_key(body, "metadata", SENT_METADATA),
    maps=lambda conv: _has(
        conv, id=CONV, user_id="alice", workspace_id=WS, metadata=RETURNED_METADATA
    ),
),
```

The route, whose `result` is the `CONVERSATION` field map:

```python
"create_conversation": Route(
    "POST",
    "/conversations",
    body={"user_id": "userId", "metadata": "metadata"},
    result=CONVERSATION,
),
```

The namespace method in `neo4j_nams/client.py`:

```python
d = await self._t.request(
    "create_conversation",
    {
        "user_id": user_id,
        "metadata": metadata,
    },
)
return P.parse_conversation(d)
```
