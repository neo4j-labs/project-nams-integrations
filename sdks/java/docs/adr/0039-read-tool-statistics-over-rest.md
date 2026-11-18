---
status: accepted
---

# Read tool statistics over REST

NAMS keeps counters per tool as Tool Calls are recorded, and `GET /v1/reasoning/tools/stats` returns them under `tools`, most-called first, narrowed to one tool by the `toolName` query parameter. Over REST, `getToolStats(toolName)` sends it, with `toolName` only when one is given, where [ADR 0029](0029-group-operations-into-the-namespaces-of-the-other-sdks.md) had it fail with `NotSupportedException`. The bridge still posts `get_tool_stats`.

Each entry is read under the names the pinned spec gives it. `ToolStats` gains a `lastUsedAt` component, the time of the tool's last call, which NAMS sends and the TCK bridge protocol does not; it is null on the bridge, and `getLastUsedAt()` is its optional view. Its `avgDurationMs` is null when NAMS sends none. A record pattern over `ToolStats` needs the new component.

The counters only grow: deleting a Conversation does not lower them.
