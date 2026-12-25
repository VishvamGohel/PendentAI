"""Device token authentication with constant-time comparison."""

from __future__ import annotations

import hmac
import logging
from fastapi import Header, HTTPException, status
from config import get_settings

logger = logging.getLogger(__name__)


def verify_device_token(
    x_device_token: str | None = Header(default=None, alias="X-Device-Token"),
) -> str:
    """Validate X-Device-Token on /v1/* endpoints.

    In production, DEVICE_API_TOKEN is mandatory.
    In development, if unset, requests are allowed with a warning so local tests run cleanly.
    """
    settings = get_settings()
    expected = settings.device_api_token

    if not expected:
        if settings.env == "development":
            return "dev-unauthenticated"
        raise HTTPException(
            status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
            detail="Server authentication is not configured.",
        )

    if not x_device_token or not hmac.compare_digest(x_device_token, expected):
        raise HTTPException(
            status_code=status.HTTP_401_UNAUTHORIZED,
            detail="Invalid or missing X-Device-Token header.",
        )
    return "device-authenticated"
