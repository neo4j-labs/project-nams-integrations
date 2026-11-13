"""Error hierarchy."""


class MemoryError(Exception):
    """Base error for all memory client failures."""


class TransportError(MemoryError):
    """HTTP/network-level failure."""

    def __init__(
        self,
        message: str,
        status_code: int | None = None,
        body: object = None,
        *,
        code: str | None = None,
        retry_after: int | None = None,
    ):
        super().__init__(message)
        self.status_code = status_code
        self.body = body
        self.code = code
        self.retry_after = retry_after


class BadRequestError(TransportError):
    """The service rejected the request as malformed (400)."""


class InvalidLimitError(BadRequestError):
    """A limit above the most the service returns (400 invalid_limit)."""

    def __init__(
        self,
        message: str,
        status_code: int | None = None,
        body: object = None,
        *,
        code: str | None = None,
        retry_after: int | None = None,
        max: int | None = None,
    ):
        super().__init__(message, status_code, body, code=code, retry_after=retry_after)
        self.max = max


class ConflictError(TransportError):
    """The request conflicts with the current state (409)."""


class UnprocessableEntityError(TransportError):
    """The request is well formed but cannot be applied (422)."""


class ExternalDatabaseError(TransportError):
    """The workspace's own database failed (424)."""


class RateLimitError(TransportError):
    """Too many requests (429)."""


class ServiceUnavailableError(TransportError):
    """The service cannot take the request now (503)."""


class ConnectionError(MemoryError):
    """Failed to connect to the backend."""


class AuthenticationError(MemoryError):
    """Bearer token rejected (401/403)."""

    def __init__(self, message: str, status_code: int | None = None, body: object = None):
        super().__init__(message)
        self.status_code = status_code
        self.body = body


class ForbiddenError(AuthenticationError):
    """The credentials are valid but may not do this (403)."""


class NotFoundError(MemoryError):
    """Resource not found (404)."""


class ValidationError(MemoryError):
    """Input failed validation."""


class NotSupportedError(MemoryError):
    """The transport cannot fulfil this method (e.g. REST has no equivalent)."""
