"""The contract harness accepts what the pinned spec declares, and rejects the rest."""

from __future__ import annotations

import pytest

from tests.contract.harness import CapturedRequest, Contract, fixture

pytestmark = pytest.mark.contract

AUTH = {"Authorization": "Bearer nams_contract-test"}


@pytest.fixture(scope="module")
def contract() -> Contract:
    return Contract.load()


def test_accepts_a_request_that_the_pinned_spec_declares(contract: Contract) -> None:
    request = CapturedRequest(
        "POST",
        "/v1/conversations/c-1/search",
        headers=AUTH,
        body={"query": "hotels", "limit": 5},
    )
    assert contract.operation_of(request) == "POST /v1/conversations/{id}/search"
    assert contract.validate_request(request) == []


def test_rejects_an_undeclared_body_field_a_wrong_query_type_and_an_undeclared_query_parameter(
    contract: Contract,
) -> None:
    search = CapturedRequest(
        "POST",
        "/v1/conversations/c-1/search",
        headers=AUTH,
        body={"query": "hotels", "threshold": 0.5},
    )
    assert "threshold" in "\n".join(contract.validate_request(search))

    listing = CapturedRequest(
        "GET", "/v1/conversations/c-1/messages", query={"limit": "many"}, headers=AUTH
    )
    assert "limit" in "\n".join(contract.validate_request(listing))

    keys = CapturedRequest(
        "GET", "/v1/auth/api-keys", query={"workspace_id": "w-1"}, headers=AUTH
    )
    assert "workspace_id" in "\n".join(contract.validate_request(keys))


def test_rejects_a_request_without_the_authorization_header_that_the_spec_declares(
    contract: Contract,
) -> None:
    request = CapturedRequest("GET", "/v1/conversations/c-1/messages")
    assert "Authorization" in "\n".join(contract.validate_request(request))


def test_rejects_a_request_that_no_operation_matches(contract: Contract) -> None:
    request = CapturedRequest("GET", "/v1/nowhere")
    assert contract.validate_request(request) == [
        "GET /v1/nowhere: no operation of the pinned spec matches"
    ]


def test_accepts_a_fixture_and_rejects_a_response_body_of_the_wrong_shape(
    contract: Contract,
) -> None:
    search = fixture("POST /v1/conversations/{id}/search")
    assert (
        contract.validate_response(
            search["operation"], search["status"], search["body"]
        )
        == []
    )
    errors = contract.validate_response(
        search["operation"], 200, {"messages": [{"id": 1}]}
    )
    assert "id" in "\n".join(errors)


def test_accepts_a_file_response_without_a_json_body_and_rejects_one_with_a_body(
    contract: Contract,
) -> None:
    operation = "GET /v1/skills/{id}/download"
    assert contract.validate_response(operation, 200, None) == []
    assert contract.validate_response(operation, 200, {"zip": "PK"}) == [
        f"{operation} 200 declares no JSON body"
    ]
