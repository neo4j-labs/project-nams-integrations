from __future__ import annotations

from collections.abc import Mapping
from dataclasses import dataclass


@dataclass(frozen=True)
class E2ESettings:
    endpoint: str
    api_key: str


@dataclass(frozen=True)
class E2ESetup:
    settings: E2ESettings | None
    skip_reason: str | None


def read_e2e_settings(environ: Mapping[str, str]) -> E2ESetup:
    api_key = environ.get("MEMORY_API_KEY", "").strip()
    endpoint = environ.get("MEMORY_ENDPOINT", "").strip()
    missing = [
        name
        for name, value in (("MEMORY_API_KEY", api_key), ("MEMORY_ENDPOINT", endpoint))
        if not value
    ]
    if missing:
        verb = "are" if len(missing) > 1 else "is"
        return E2ESetup(
            settings=None, skip_reason=f"{' and '.join(missing)} {verb} not set"
        )
    return E2ESetup(
        settings=E2ESettings(endpoint=endpoint, api_key=api_key), skip_reason=None
    )
