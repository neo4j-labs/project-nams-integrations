"""Unit tests for the e2e settings helper."""

from __future__ import annotations

import pytest

from tests.e2e._settings import E2ESettings, read_e2e_settings

DEV = "https://nams.development.example.test/v1"


@pytest.mark.unit
class TestReadE2ESettings:
    def test_reads_endpoint_key_and_user_prefix(self):
        setup = read_e2e_settings(
            {"MEMORY_ENDPOINT": f" {DEV} ", "MEMORY_API_KEY": " key ", "MEMORY_E2E_USER_ID": "e2e-7-1-py"},
            "tck-e2e-py",
        )
        assert setup.settings == E2ESettings(endpoint=DEV, api_key="key", user_id_prefix="e2e-7-1-py")
        assert setup.skip_reason is None

    def test_uses_the_suite_prefix_when_none_is_set(self):
        setup = read_e2e_settings({"MEMORY_ENDPOINT": DEV, "MEMORY_API_KEY": "key"}, "tck-e2e-py")
        assert setup.settings is not None
        assert setup.settings.user_id_prefix == "tck-e2e-py"

    def test_skips_without_an_endpoint_instead_of_using_production(self):
        setup = read_e2e_settings({"MEMORY_API_KEY": "key"}, "tck-e2e-py")
        assert setup.settings is None
        assert setup.skip_reason == "MEMORY_ENDPOINT is not set"

    def test_skips_without_a_key(self):
        setup = read_e2e_settings({"MEMORY_ENDPOINT": DEV, "MEMORY_API_KEY": "  "}, "tck-e2e-py")
        assert setup.skip_reason == "MEMORY_API_KEY is not set"

    def test_names_both_variables_when_both_are_missing(self):
        setup = read_e2e_settings({}, "tck-e2e-py")
        assert setup.skip_reason == "MEMORY_API_KEY and MEMORY_ENDPOINT are not set"
