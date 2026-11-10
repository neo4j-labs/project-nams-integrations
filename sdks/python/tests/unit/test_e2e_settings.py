"""Unit tests for the e2e settings helper."""

from __future__ import annotations

import pytest

from tests.e2e._settings import E2ESettings, read_e2e_settings

DEV = "https://nams.development.example.test/v1"


@pytest.mark.unit
class TestReadE2ESettings:
    def test_reads_endpoint_and_key(self):
        setup = read_e2e_settings(
            {"MEMORY_ENDPOINT": f" {DEV} ", "MEMORY_API_KEY": " key "}
        )
        assert setup.settings == E2ESettings(endpoint=DEV, api_key="key")
        assert setup.skip_reason is None

    def test_skips_without_an_endpoint_instead_of_using_production(self):
        setup = read_e2e_settings({"MEMORY_API_KEY": "key"})
        assert setup.settings is None
        assert setup.skip_reason == "MEMORY_ENDPOINT is not set"

    def test_skips_without_a_key(self):
        setup = read_e2e_settings({"MEMORY_ENDPOINT": DEV, "MEMORY_API_KEY": "  "})
        assert setup.skip_reason == "MEMORY_API_KEY is not set"

    def test_names_both_variables_when_both_are_missing(self):
        setup = read_e2e_settings({})
        assert setup.skip_reason == "MEMORY_API_KEY and MEMORY_ENDPOINT are not set"
