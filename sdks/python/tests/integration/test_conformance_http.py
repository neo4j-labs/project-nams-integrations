"""The conformance server over a real socket: routing, bodies and replies."""

from __future__ import annotations

import threading

import httpx
import pytest

from conformance.server import BridgeServer
from neo4j_nams import MemoryClient

pytestmark = pytest.mark.integration


@pytest.fixture
def server_url():
    client = MemoryClient(endpoint="http://upstream.test")
    server = BridgeServer(client, ("127.0.0.1", 0))
    thread = threading.Thread(
        target=server.serve_forever, kwargs={"poll_interval": 0.01}, daemon=True
    )
    thread.start()
    yield f"http://127.0.0.1:{server.server_address[1]}"
    server.shutdown()
    thread.join()
    server.run(client.close())
    server.server_close()


def test_setup_replies_json(server_url):
    response = httpx.post(f"{server_url}/setup")

    assert response.status_code == 200
    assert response.headers["content-type"] == "application/json"
    assert response.json() == {"ok": True, "protocol_version": "0.2.0"}


def test_void_reply_has_no_body(server_url):
    response = httpx.post(f"{server_url}/teardown")

    assert response.status_code == 204
    assert response.content == b""


def test_request_body_reaches_the_method(server_url):
    response = httpx.post(f"{server_url}/add_message", json={"session_id": "s1", "role": "user"})

    assert response.status_code == 400
    assert response.json() == {"error": "Missing parameter: content"}
