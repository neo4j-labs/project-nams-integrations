"""REST failures as typed errors, and when the client sends a request again."""

from __future__ import annotations

import asyncio
import json
import threading
import time
from collections.abc import Iterator
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

import httpx
import pytest
import respx

from neo4j_nams import (
    AuthenticationError,
    BadRequestError,
    ConflictError,
    ExternalDatabaseError,
    ForbiddenError,
    InvalidLimitError,
    MemoryClient,
    MemoryConnectionError,
    RateLimitError,
    ServiceUnavailableError,
    TransportError,
    UnprocessableEntityError,
)

ENDPOINT = "https://memory.test/v1"


@pytest.fixture
async def client():
    c = MemoryClient(endpoint=ENDPOINT, api_key="nams_test_key")
    yield c
    await c.close()


@pytest.mark.integration
@respx.mock
async def test_403_is_a_forbidden_error_that_is_still_an_authentication_error(client: MemoryClient):
    respx.get(f"{ENDPOINT}/conversations").mock(
        return_value=httpx.Response(403, json={"error": "not a member of workspace"})
    )

    with pytest.raises(ForbiddenError) as raised:
        await client.short_term.list_conversations()

    assert isinstance(raised.value, AuthenticationError)
    assert raised.value.status_code == 403
    assert str(raised.value) == "list_conversations failed: HTTP 403: not a member of workspace"


@pytest.mark.integration
@respx.mock
async def test_a_401_names_the_method_status_code_and_text(client: MemoryClient):
    respx.get(f"{ENDPOINT}/conversations").mock(
        return_value=httpx.Response(401, json={"error": "unauthorized", "message": "invalid API key"})
    )

    with pytest.raises(AuthenticationError) as raised:
        await client.short_term.list_conversations()

    assert str(raised.value) == "list_conversations failed: HTTP 401: unauthorized: invalid API key"


@pytest.mark.integration
@respx.mock
async def test_a_body_that_says_nothing_names_only_the_method_and_status(client: MemoryClient):
    respx.get(f"{ENDPOINT}/conversations").mock(return_value=httpx.Response(500, text="upstream broke"))

    with pytest.raises(TransportError) as raised:
        await client.short_term.list_conversations()

    assert str(raised.value) == "list_conversations failed: HTTP 500"


@pytest.mark.integration
@respx.mock
async def test_an_authentication_error_carries_the_parsed_body(client: MemoryClient):
    respx.get(f"{ENDPOINT}/conversations").mock(
        return_value=httpx.Response(403, json={"error": "not a member of workspace"})
    )

    with pytest.raises(AuthenticationError) as raised:
        await client.short_term.list_conversations()

    assert raised.value.body == {"error": "not a member of workspace"}


@pytest.mark.integration
@respx.mock
async def test_connect_raises_forbidden_error_on_403(client: MemoryClient):
    respx.get(f"{ENDPOINT}/conversations").mock(
        return_value=httpx.Response(403, json={"error": "not a member of workspace"})
    )

    with pytest.raises(ForbiddenError) as raised:
        await client.connect()

    assert raised.value.status_code == 403


@pytest.mark.integration
@respx.mock
async def test_connect_raises_bad_request_error_on_400_as_nams_answers_an_admin_key_without_a_workspace(
    client: MemoryClient,
):
    respx.get(f"{ENDPOINT}/conversations").mock(
        return_value=httpx.Response(400, json={"error": "workspace_id required"})
    )

    with pytest.raises(BadRequestError) as raised:
        await client.connect()

    assert raised.value.status_code == 400
    assert raised.value.code == "workspace_id required"
    assert raised.value.body == {"error": "workspace_id required"}
    assert str(raised.value) == "connect failed: HTTP 400: workspace_id required"


STATUS_TYPES = [
    (400, {"error": "bad_request", "message": "limit must be a number"}, BadRequestError),
    (409, {"error": "database_unavailable", "message": "workspace database is unavailable"}, ConflictError),
    (422, {"error": "cross_user_merge", "message": "entities belong to different users"}, UnprocessableEntityError),
    (424, {"error": "external_database_error", "message": "the workspace database refused the connection"}, ExternalDatabaseError),
    (429, {"error": "rate_limited", "message": "too many requests"}, RateLimitError),
    (503, {"error": "user_partition_not_ready", "message": "partition is not ready", "workspaceId": "ws-1"}, ServiceUnavailableError),
    (404, {"error": "conversation not found"}, TransportError),
    (500, {"error": "internal", "message": "unexpected failure"}, TransportError),
]


@pytest.mark.integration
@pytest.mark.parametrize(("status", "body", "expected"), STATUS_TYPES)
@respx.mock
async def test_each_status_raises_its_own_type(client: MemoryClient, status, body, expected):
    respx.get(f"{ENDPOINT}/conversations").mock(return_value=httpx.Response(status, json=body))

    with pytest.raises(TransportError) as raised:
        await client.short_term.list_conversations()

    assert type(raised.value) is expected
    assert raised.value.status_code == status


@pytest.mark.integration
@respx.mock
async def test_a_transport_error_carries_the_services_code(client: MemoryClient):
    respx.get(f"{ENDPOINT}/conversations").mock(
        return_value=httpx.Response(
            409, json={"error": "database_unavailable", "message": "workspace database is unavailable"}
        )
    )

    with pytest.raises(ConflictError) as raised:
        await client.short_term.list_conversations()

    assert raised.value.code == "database_unavailable"


@pytest.mark.integration
@respx.mock
async def test_a_type_the_active_ontology_does_not_declare_is_a_schema_violation(
    client: MemoryClient,
):
    body = {
        "error": "schema_violation",
        "message": 'Type "Spaceship" is not declared in the active ontology (revision 2)',
        "declared_types": ["Person", "Hotel"],
    }
    respx.post(f"{ENDPOINT}/entities").mock(return_value=httpx.Response(422, json=body))

    with pytest.raises(UnprocessableEntityError) as raised:
        await client.long_term.add_entity("Enterprise", "Spaceship")

    assert (raised.value.status_code, raised.value.code, raised.value.body) == (
        422,
        "schema_violation",
        body,
    )


@pytest.mark.integration
@respx.mock
async def test_a_code_field_is_the_code_when_error_is_free_text(client: MemoryClient):
    respx.get(f"{ENDPOINT}/conversations").mock(
        return_value=httpx.Response(
            409, json={"code": "database_busy", "error": "the workspace database is busy"}
        )
    )

    with pytest.raises(ConflictError) as raised:
        await client.short_term.list_conversations()

    assert raised.value.code == "database_busy"


@pytest.mark.integration
@respx.mock
async def test_the_message_gives_the_status_code_and_text(client: MemoryClient):
    respx.get(f"{ENDPOINT}/conversations").mock(
        return_value=httpx.Response(
            409, json={"error": "database_unavailable", "message": "workspace database is unavailable"}
        )
    )

    with pytest.raises(ConflictError) as raised:
        await client.short_term.list_conversations()

    assert str(raised.value) == (
        "list_conversations failed: HTTP 409: database_unavailable: workspace database is unavailable"
    )


@pytest.mark.integration
@respx.mock
async def test_invalid_limit_carries_the_most_the_service_returns(client: MemoryClient):
    respx.get(f"{ENDPOINT}/conversations").mock(
        return_value=httpx.Response(
            400, json={"error": "invalid_limit", "message": "limit must be at most 100", "max": 100}
        )
    )

    with pytest.raises(InvalidLimitError) as raised:
        await client.short_term.list_conversations(limit=500)

    assert isinstance(raised.value, BadRequestError)
    assert raised.value.max == 100


@pytest.mark.integration
@respx.mock
async def test_retry_after_is_read_in_seconds(client: MemoryClient):
    respx.get(f"{ENDPOINT}/conversations").mock(
        return_value=httpx.Response(
            429,
            headers={"Retry-After": "3600"},
            json={"error": "rate_limited", "message": "too many requests"},
        )
    )

    with pytest.raises(RateLimitError) as raised:
        await client.short_term.list_conversations()

    assert raised.value.retry_after == 3600


CONVERSATION = "11111111-1111-1111-1111-111111111111"
MESSAGES = f"{ENDPOINT}/conversations/{CONVERSATION}/messages"
MESSAGE = {
    "id": "22222222-2222-2222-2222-222222222222",
    "conversationId": CONVERSATION,
    "role": "user",
    "content": "Find hotels in Zermatt",
    "createdAt": "2026-11-12T00:00:00Z",
}


def refusal(status: int, code: str, retry_after: str | None = None) -> httpx.Response:
    headers = {} if retry_after is None else {"Retry-After": retry_after}
    return httpx.Response(status, headers=headers, json={"error": code, "message": f"refused: {code}"})


async def add_message(c: MemoryClient):
    return await c.short_term.add_message(CONVERSATION, "user", "Find hotels in Zermatt")


@pytest.mark.integration
@respx.mock
async def test_sends_a_post_again_after_a_refusal_made_before_acting(client: MemoryClient):
    route = respx.post(MESSAGES).mock(
        side_effect=[refusal(503, "writes_paused", "0"), httpx.Response(201, json=MESSAGE)]
    )

    message = await add_message(client)

    assert message.id == MESSAGE["id"]
    assert route.call_count == 2


@pytest.mark.integration
@respx.mock
async def test_gives_up_after_two_retries_by_default(client: MemoryClient):
    busy = refusal(409, "database_busy", "0")
    route = respx.post(MESSAGES).mock(side_effect=[busy, busy, busy, httpx.Response(201, json=MESSAGE)])

    with pytest.raises(ConflictError):
        await add_message(client)

    assert route.call_count == 3


@pytest.mark.integration
@respx.mock
async def test_fails_at_once_when_retry_after_is_longer_than_120_seconds(client: MemoryClient):
    route = respx.post(MESSAGES).mock(
        side_effect=[refusal(503, "writes_paused", "121"), httpx.Response(201, json=MESSAGE)]
    )

    with pytest.raises(ServiceUnavailableError) as raised:
        await asyncio.wait_for(add_message(client), 2)

    assert raised.value.retry_after == 121
    assert route.call_count == 1


@pytest.mark.integration
@respx.mock
async def test_sends_a_post_again_after_a_429_rate_limited_with_retry_after(client: MemoryClient):
    route = respx.post(MESSAGES).mock(
        side_effect=[refusal(429, "rate_limited", "0"), httpx.Response(201, json=MESSAGE)]
    )

    await add_message(client)

    assert route.call_count == 2


async def list_conversations(c: MemoryClient):
    return await c.short_term.list_conversations()


async def delete_conversation(c: MemoryClient):
    return await c.short_term.delete_conversation(CONVERSATION)


NOT_SENT_AGAIN = [
    pytest.param("POST", MESSAGES, refusal(409, "database_busy"), add_message, id="a listed code without Retry-After"),
    pytest.param("POST", MESSAGES, refusal(503, "db_unreachable", "0"), add_message, id="Retry-After on an unlisted code"),
    pytest.param("POST", MESSAGES, refusal(429, "too_many_attempts", "0"), add_message, id="a 429 with another code and Retry-After"),
    pytest.param("POST", MESSAGES, refusal(429, "too_many_attempts"), add_message, id="a 429 without Retry-After"),
    pytest.param(
        "POST", MESSAGES, refusal(503, "writes_paused", "Wed, 21 Oct 2026 07:28:00 GMT"), add_message,
        id="Retry-After as an HTTP date",
    ),
    pytest.param("GET", f"{ENDPOINT}/conversations", refusal(502, "bad_gateway"), list_conversations, id="a 502 on a GET"),
    pytest.param(
        "DELETE", f"{ENDPOINT}/conversations/{CONVERSATION}", refusal(503, "db_unreachable", "0"), delete_conversation,
        id="a 503 with an unlisted code and Retry-After on a DELETE",
    ),
    pytest.param("POST", MESSAGES, refusal(502, "bad_gateway"), add_message, id="a 502 on a POST"),
]


@pytest.mark.integration
@pytest.mark.parametrize(("verb", "url", "reply", "call"), NOT_SENT_AGAIN)
@respx.mock
async def test_does_not_send_again_outside_the_rule(client: MemoryClient, verb, url, reply, call):
    route = respx.route(method=verb, url=url).mock(side_effect=[reply, httpx.Response(201, json=MESSAGE)])

    with pytest.raises(TransportError):
        await call(client)

    assert route.call_count == 1


DROPPED = httpx.RemoteProtocolError("Server disconnected without sending a response.")


@pytest.mark.integration
@respx.mock
async def test_sends_a_get_again_after_a_dropped_connection(client: MemoryClient):
    respx.get(f"{ENDPOINT}/conversations").mock(
        side_effect=[DROPPED, httpx.Response(200, json={"conversations": []})]
    )
    loop = asyncio.get_running_loop()
    started = loop.time()

    page = await list_conversations(client)

    assert page.conversations == []
    assert loop.time() - started >= 0.45


ENTITY = "33333333-3333-3333-3333-333333333333"


async def update_entity(c: MemoryClient):
    return await c.long_term.update_entity(ENTITY, name="Alice Smith")


@pytest.mark.integration
@pytest.mark.parametrize(
    ("verb", "url", "success", "call"),
    [
        pytest.param(
            "PUT", f"{ENDPOINT}/entities/{ENTITY}",
            httpx.Response(200, json={"status": "updated", "entity": {"id": ENTITY, "name": "Alice Smith", "type": "person"}}),
            update_entity, id="PUT",
        ),
        pytest.param(
            "DELETE", f"{ENDPOINT}/conversations/{CONVERSATION}", httpx.Response(204),
            delete_conversation, id="DELETE",
        ),
    ],
)
@respx.mock
async def test_sends_a_put_or_delete_again_after_a_dropped_connection(client: MemoryClient, verb, url, success, call):
    route = respx.route(method=verb, url=url).mock(side_effect=[DROPPED, success])

    await call(client)

    assert route.call_count >= 2


@pytest.mark.integration
@respx.mock
async def test_does_not_send_a_post_again_after_a_dropped_connection(client: MemoryClient):
    route = respx.post(MESSAGES).mock(side_effect=[DROPPED, httpx.Response(201, json=MESSAGE)])

    with pytest.raises(MemoryConnectionError):
        await add_message(client)

    assert route.call_count == 1


@pytest.mark.integration
@respx.mock
async def test_sends_a_get_again_after_it_times_out(client: MemoryClient):
    respx.get(f"{ENDPOINT}/conversations").mock(
        side_effect=[httpx.ReadTimeout("timed out"), httpx.Response(200, json={"conversations": []})]
    )

    assert (await list_conversations(client)).conversations == []


class _SlowDelete(BaseHTTPRequestHandler):
    """Answers each DELETE with deleted, 0.3 seconds after it arrives."""

    sent = 0

    def do_DELETE(self) -> None:
        type(self).sent += 1
        time.sleep(0.3)
        body = json.dumps({"status": "deleted", "deleted": {}}).encode()
        self.send_response(200)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def log_message(self, *args: object) -> None:
        pass


@pytest.fixture
def slow_delete_endpoint() -> Iterator[str]:
    _SlowDelete.sent = 0
    server = ThreadingHTTPServer(("127.0.0.1", 0), _SlowDelete)
    thread = threading.Thread(target=server.serve_forever, daemon=True)
    thread.start()
    yield f"http://127.0.0.1:{server.server_address[1]}/v1"
    server.shutdown()
    server.server_close()


@pytest.mark.integration
async def test_clear_all_data_waits_longer_than_the_client_timeout(
    slow_delete_endpoint: str,
):
    c = MemoryClient(
        endpoint=slow_delete_endpoint,
        api_key="nams_test_key",
        timeout=0.1,
        max_retries=0,
    )

    try:
        await c.clear_all_data()
    finally:
        await c.close()

    assert _SlowDelete.sent == 1


@pytest.mark.integration
@respx.mock
async def test_sends_once_with_max_retries_zero():
    route = respx.post(MESSAGES).mock(
        side_effect=[refusal(503, "writes_paused", "0"), httpx.Response(201, json=MESSAGE)]
    )
    c = MemoryClient(endpoint=ENDPOINT, api_key="nams_test_key", max_retries=0)

    try:
        with pytest.raises(ServiceUnavailableError):
            await add_message(c)
    finally:
        await c.close()

    assert route.call_count == 1


@pytest.mark.integration
@respx.mock
async def test_fails_at_once_when_retry_after_is_longer_than_max_retry_wait():
    route = respx.post(MESSAGES).mock(
        side_effect=[refusal(409, "database_busy", "6"), httpx.Response(201, json=MESSAGE)]
    )
    c = MemoryClient(endpoint=ENDPOINT, api_key="nams_test_key", max_retry_wait=5)

    try:
        with pytest.raises(ConflictError):
            await asyncio.wait_for(add_message(c), 2)
    finally:
        await c.close()

    assert route.call_count == 1


@pytest.mark.integration
@respx.mock
async def test_cancelling_the_task_stops_the_wait_before_a_retry(client: MemoryClient):
    route = respx.post(MESSAGES).mock(
        side_effect=[refusal(503, "writes_paused", "60"), httpx.Response(201, json=MESSAGE)]
    )
    task = asyncio.create_task(add_message(client))
    await asyncio.sleep(0.1)

    task.cancel()

    with pytest.raises(asyncio.CancelledError):
        await asyncio.wait_for(task, 2)
    assert route.call_count == 1


@pytest.mark.integration
@respx.mock
async def test_cancelling_the_task_stops_a_request_in_flight_without_sending_it_again(client: MemoryClient):
    sent = 0

    async def slow(_request: httpx.Request) -> httpx.Response:
        nonlocal sent
        sent += 1
        await asyncio.sleep(1)
        return httpx.Response(200, json={"conversations": []})

    respx.get(f"{ENDPOINT}/conversations").mock(side_effect=slow)
    task = asyncio.create_task(list_conversations(client))
    await asyncio.sleep(0.1)

    task.cancel()

    with pytest.raises(asyncio.CancelledError):
        await asyncio.wait_for(task, 2)
    assert sent == 1
