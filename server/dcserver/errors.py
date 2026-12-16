"""The refusal every service raises and the API answers as `{"error": CODE[, "field": FIELD]}`."""
from __future__ import annotations

from starlette.requests import Request
from starlette.responses import JSONResponse


class ServiceError(Exception):
    """A refused request: [code] (the answer's `error`), HTTP [status] and the offending [field], if any.
    Subclassed per service (proposals, idea box, shares) so a caller can catch only its own."""

    def __init__(self, code: str, status: int, field: str | None = None) -> None:
        super().__init__(code)
        self.code = code
        self.status = status
        self.field = field


def error_body(exc: ServiceError) -> dict[str, str]:
    body = {"error": exc.code}
    if exc.field:
        body["field"] = exc.field
    return body


def service_error_handler(headers: dict[str, str] | None = None):
    """The exception handler of [ServiceError] for an app; [headers] added to the answer."""

    async def handler(_: Request, exc: ServiceError) -> JSONResponse:
        return JSONResponse(error_body(exc), status_code=exc.status, headers=headers)

    return handler
