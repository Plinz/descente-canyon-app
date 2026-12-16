from __future__ import annotations

import pytest
from fastapi import FastAPI
from fastapi.testclient import TestClient

from dcserver.api import create_app
from dcserver.canyons.service import ProposalError
from dcserver.errors import ServiceError, error_body, service_error_handler
from dcserver.feedback.service import FeedbackError
from dcserver.shares.service import ShareError

from .conftest import new_install_key

SERVICE_ERRORS = (ProposalError, FeedbackError, ShareError)


def test_the_three_service_errors_share_one_base():
    for kind in SERVICE_ERRORS:
        error = kind("BAD_THING", 422, "text")
        assert isinstance(error, ServiceError)
        assert (error.code, error.status, error.field, str(error)) == ("BAD_THING", 422, "text", "BAD_THING")
        assert kind("NOT_FOUND", 404).field is None
    # Catching one service's error does not catch another's.
    assert not issubclass(ProposalError, FeedbackError) and not issubclass(ShareError, ProposalError)


def test_the_body_has_the_field_only_when_there_is_one():
    assert error_body(ShareError("NOT_FOUND", 404)) == {"error": "NOT_FOUND"}
    assert error_body(ShareError("NOT_FOUND", 404, "")) == {"error": "NOT_FOUND"}
    assert error_body(FeedbackError("TEXT_TOO_SHORT", 422, "text")) == {"error": "TEXT_TOO_SHORT", "field": "text"}


@pytest.mark.parametrize("headers", [None, {"Cache-Control": "no-store"}])
def test_the_handler_answers_each_error_the_same_way(headers):
    app = FastAPI()
    app.add_exception_handler(ServiceError, service_error_handler(headers))

    @app.get("/{kind}/{field}")
    async def fail(kind: int, field: str):
        raise SERVICE_ERRORS[kind]("INVALID_X", 422, None if field == "-" else field)

    with TestClient(app) as client:
        for index in range(len(SERVICE_ERRORS)):
            with_field = client.get(f"/{index}/cotation")
            assert with_field.status_code == 422
            assert with_field.json() == {"error": "INVALID_X", "field": "cotation"}
            assert client.get(f"/{index}/-").json() == {"error": "INVALID_X"}
            assert with_field.headers.get("cache-control") == (headers or {}).get("Cache-Control")


def test_the_public_api_answers_with_the_body_and_no_store(settings):
    headers = {"X-Install-Key": new_install_key()}
    with TestClient(create_app(settings)) as client:
        short = client.post("/v1/feedback", json={"kind": "BUG", "text": "court"}, headers=headers)
        assert (short.status_code, short.json()) == (422, {"error": "TEXT_TOO_SHORT", "field": "text"})
        missing = client.get("/v1/shares/abcdefgh")
        assert (missing.status_code, missing.json()) == (404, {"error": "NOT_FOUND"})
        for response in (short, missing):
            assert response.headers["cache-control"] == "no-store"
