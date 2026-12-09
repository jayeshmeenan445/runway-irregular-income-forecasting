
from __future__ import annotations

import hmac
import os
from pathlib import Path

from fastapi import Depends, FastAPI, Header, HTTPException, status
from fastapi.responses import JSONResponse

from .engine import generate_forecast
from .models import ForecastRequest, ForecastResponse
from .backtesting import BacktestRequest, BacktestResponse, run_backtest
from .scenarios import ScenarioRequest, ScenarioResponse, run_scenario

MAX_REQUEST_BYTES = 1_048_576


class RequestSizeLimitMiddleware:
    """ASGI middleware that caps streamed request bodies."""

    def __init__(self, app, max_bytes: int):
        self.app = app
        self.max_bytes = max_bytes

    async def __call__(self, scope, receive, send):
        protected_paths = {
            "/api/v1/forecast",
            "/api/v1/backtest",
            "/api/v1/scenario",
        }

        if scope["type"] != "http" or scope.get("path") not in protected_paths:
            await self.app(scope, receive, send)
            return

        headers = {
            key.lower(): value
            for key, value in scope.get("headers", [])
        }

        content_length = headers.get(b"content-length")

        if content_length is not None:
            try:
                declared_length = int(content_length)
            except ValueError:
                response = JSONResponse(
                    status_code=status.HTTP_400_BAD_REQUEST,
                    content={"detail": "Invalid Content-Length header."},
                )
                await response(scope, receive, send)
                return

            if declared_length > self.max_bytes:
                response = JSONResponse(
                    status_code=status.HTTP_413_CONTENT_TOO_LARGE,
                    content={"detail": "Request body exceeds the 1 MiB limit."},
                )
                await response(scope, receive, send)
                return

        body = bytearray()
        more_body = True

        while more_body:
            message = await receive()

            if message["type"] == "http.disconnect":
                return

            if message["type"] != "http.request":
                continue

            body.extend(message.get("body", b""))

            if len(body) > self.max_bytes:
                response = JSONResponse(
                    status_code=status.HTTP_413_CONTENT_TOO_LARGE,
                    content={"detail": "Request body exceeds the 1 MiB limit."},
                )
                await response(scope, receive, send)
                return

            more_body = message.get("more_body", False)

        replayed = False

        async def replay_receive():
            nonlocal replayed

            if not replayed:
                replayed = True
                return {
                    "type": "http.request",
                    "body": bytes(body),
                    "more_body": False,
                }

            return await receive()

        await self.app(scope, replay_receive, send)


def load_service_token() -> str:
    """Load the shared per-user token file, falling back to the environment."""
    configured_path = os.environ.get("RUNWAY_ANALYTICS_TOKEN_FILE", "").strip()

    token_path = (
        Path(configured_path)
        if configured_path
        else Path.home() / ".runway" / "analytics.token"
    )

    if token_path.is_file():
        try:
            token = token_path.read_text(encoding="utf-8").strip()
        except OSError as exception:
            raise HTTPException(
                status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
                detail="Analytics service token file cannot be read.",
            ) from exception
    else:
        token = os.environ.get("RUNWAY_ANALYTICS_TOKEN", "").strip()

    if any(character.isspace() for character in token):
        raise HTTPException(
            status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
            detail="Analytics service token configuration is invalid.",
        )

    return token


def create_app() -> FastAPI:
    application = FastAPI(
        title="Runway Analytics Service",
        version="0.1.0",
        docs_url=None,
        redoc_url=None,
        openapi_url=None,
    )

    application.add_middleware(
        RequestSizeLimitMiddleware,
        max_bytes=MAX_REQUEST_BYTES,
    )

    def require_service_token(
        authorization: str | None = Header(default=None),
    ) -> None:
        expected_token = load_service_token()

        if not expected_token:
            raise HTTPException(
                status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
                detail="Analytics service authentication is not configured.",
            )

        supplied_token = ""

        if authorization and authorization.startswith("Bearer "):
            supplied_token = authorization[7:]

        if (
            not supplied_token
            or not hmac.compare_digest(supplied_token, expected_token)
        ):
            raise HTTPException(
                status_code=status.HTTP_401_UNAUTHORIZED,
                detail="Invalid analytics service credentials.",
                headers={"WWW-Authenticate": "Bearer"},
            )

    @application.get("/health")
    async def health() -> dict[str, str]:
        return {"status": "UP"}

    @application.post(
        "/api/v1/forecast",
        response_model=ForecastResponse,
        dependencies=[Depends(require_service_token)],
    )
    async def forecast(payload: ForecastRequest) -> ForecastResponse:
        return generate_forecast(payload)

    @application.post(
        "/api/v1/backtest",
        response_model=BacktestResponse,
        dependencies=[Depends(require_service_token)],
    )
    async def backtest(payload: BacktestRequest) -> BacktestResponse:
        return run_backtest(payload)

    @application.post(
        "/api/v1/scenario",
        response_model=ScenarioResponse,
        dependencies=[Depends(require_service_token)],
    )
    async def scenario(payload: ScenarioRequest) -> ScenarioResponse:
        try:
            return run_scenario(payload)
        except ValueError as exception:
            raise HTTPException(
                status_code=status.HTTP_422_UNPROCESSABLE_ENTITY,
                detail=str(exception),
            ) from exception

    return application


app = create_app()
