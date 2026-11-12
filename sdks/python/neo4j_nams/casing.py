"""snake_case ↔ camelCase translation for wire payloads."""

from __future__ import annotations

import re
from collections.abc import Callable
from typing import Any

_SNAKE_RE = re.compile(r"_([a-z0-9])")
_CAMEL_RE = re.compile(r"([A-Z])")


def _camel_key(s: str) -> str:
    return _SNAKE_RE.sub(lambda m: m.group(1).upper(), s)


def _snake_key(s: str) -> str:
    return _CAMEL_RE.sub(lambda m: "_" + m.group(1).lower(), s)


# Keys whose value is the caller's own data, with keys that NAMS uses as
# written: metadata, entity and relationship properties, Cypher params and
# result rows, tool-call payloads and trace metrics. The value passes through
# unchanged, nested keys included.
_USER_DATA_KEYS = frozenset(
    {
        "metadata",
        "properties",
        "params",
        "rows",
        "input",
        "output",
        "arguments",
        "result",
        "metrics",
    }
)


def _convert_keys(value: Any, convert_key: Callable[[str], str]) -> Any:
    if isinstance(value, dict):
        return {
            convert_key(k): v if k in _USER_DATA_KEYS else _convert_keys(v, convert_key)
            for k, v in value.items()
        }
    if isinstance(value, list):
        return [_convert_keys(v, convert_key) for v in value]
    return value


def snake_to_camel(value: Any) -> Any:
    return _convert_keys(value, _camel_key)


def camel_to_snake(value: Any) -> Any:
    return _convert_keys(value, _snake_key)
