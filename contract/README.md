# Contract

How to map a `pending` operation in all six SDKs, and how the files in
`contract/` are written and checked: read it before you map an operation or
change a file in `contract/`.

Paths are from the repository root.

## Files

- **`contract/nams-openapi.json` is the pinned spec** (OpenAPI 3.0.x), and
  `contract/nams-source.json` records the NAMS commit and PR that it came
  from. The bot PR of the NAMS sync job updates both with
  `.github/scripts/sync-spec.js`, which pins the generated spec with
  `.github/scripts/pin-spec.js` (the production host in place of the host that
  generated it), adds each new operation to the coverage manifest as
  `pending`, and removes each removed operation that no SDK maps.
- **`contract/coverage.json` is the coverage manifest**: one entry per
  operation, keyed `METHOD /path` as the pinned spec writes the path. An entry
  is `{"excluded": "<reason>"}`, or has one value per language (`typescript`,
  `python`, `go`, `csharp`, `r`, `java`): `"pending"`, or the method that
  sends the operation, as a caller writes it (see the example below).
- **`contract/fixtures/`** holds one success response for each operation that
  an SDK maps, shared by the six SDKs and named after the operation:
  `post-v1-conversations-id-messages.json` for
  `POST /v1/conversations/{id}/messages`.

## Checks

- **`node .github/scripts/check-coverage.js`**, which the Contract workflow
  runs on every PR, fails when the coverage manifest and the pinned spec
  disagree, when an `excluded` entry has no reason, or when the file is not in
  canonical form (operations sorted, languages in the order above, two-space
  indent, final newline). `pending` does not fail it; it lists the pending
  operations.
- **`node --test 'contract/*.test.js'`** checks each fixture against the
  pinned spec.
- **Each SDK has one contract test per method that the coverage manifest maps
  for its language**, and a test that fails when the two differ.
- **An expected failure names its plan item** (`it.fails`,
  `xfail(strict=True)`, `expectGap`, `Gap.Expect`, `expect_gap`,
  `Gap.expect`). A marked test that passes fails the build, so the PR that
  fixes the gap removes the marker.

## Mapping a `pending` operation

`check-coverage.js` lists the pending operations, and a bot PR's description
lists the ones it added. Map each in all six SDKs, in one chunk PR:

1. **Read the operation** in the pinned spec: parameters, request body,
   success response and security. Use one namespace and method name in every
   SDK, each in its own casing. When an SDK maps the operation already, use
   its names. In TypeScript, Python, Go, C# and R, the route table is keyed by
   the bridge method name, in snake_case: the TCK bridge protocol's name when
   the protocol has one.
2. **Fixture and coverage manifest (red).** Add the operation's fixture unless
   it exists, and set each language's entry in the coverage manifest to the
   method name.
3. **Each SDK.** Add the method as the SDK's `AGENTS.md` says: its contract
   test case first, then its route, its namespace method and its bridge
   transport, which sends the bridge method when the TCK bridge protocol has
   one.
4. **Green.** Run each SDK's unit and contract tests and its build, then
   `node .github/scripts/check-coverage.js` and
   `node --test 'contract/*.test.js'`.
5. **Changelog.** Add a changelog entry to each SDK.

### Example: `POST /v1/conversations`

Its entry in the coverage manifest names the method in each SDK:

```json
"POST /v1/conversations": {
  "typescript": "shortTerm.createConversation",
  "python": "short_term.create_conversation",
  "go": "ShortTerm.CreateConversation",
  "csharp": "ShortTerm.CreateConversationAsync",
  "r": "short_term$create_conversation",
  "java": "shortTerm().createConversation"
},
```

Its fixture, `contract/fixtures/post-v1-conversations.json`:

```json
{
  "operation": "POST /v1/conversations",
  "status": 201,
  "body": {
    "id": "3f2b8c1e-5d4a-4e7b-9c6f-000000000001",
    "userId": "alice",
    "workspaceId": "3f2b8c1e-5d4a-4e7b-9c6f-000000000071",
    "metadata": {
      "sourceApp": "docs"
    }
  }
}
```

The TCK bridge protocol has `POST /create_conversation`, so the bridge method
name is `create_conversation`, and each bridge transport sends it.
