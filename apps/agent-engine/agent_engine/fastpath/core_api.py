import asyncio
import time
from typing import Protocol

import httpx

from agent_engine.config import Settings
from agent_engine.fastpath.errors import CoreApiError, CoreApiUnavailableError


class CoreApiGateway(Protocol):
    """Fast Path 所需的 Java 只读接口协议。"""

    async def get_order(self, order_no: str) -> dict:
        """查询订单。"""
        ...

    async def get_refunds(self, order_no: str) -> dict:
        """查询订单退款进度。"""
        ...


class CoreApiClient:
    """带短期 JWT 缓存和一次过期刷新的 Java 只读客户端。"""

    def __init__(self, settings: Settings):
        """初始化共享 HTTP 客户端和 JWT 缓存。"""
        self._settings = settings
        self._client = httpx.AsyncClient(
            base_url=settings.normalized_core_api_base_url,
            timeout=settings.core_api_timeout_seconds,
        )
        self._access_token = settings.core_api_access_token.get_secret_value() or None
        self._expires_at = float("inf") if self._access_token else 0.0
        self._auth_lock = asyncio.Lock()

    async def close(self) -> None:
        """关闭共享 HTTP 连接池。"""
        await self._client.aclose()

    async def get_order(self, order_no: str) -> dict:
        """调用 Java 订单查询接口。"""
        return await self._get_json(f"/api/orders/{order_no}")

    async def get_refunds(self, order_no: str) -> dict:
        """调用 Java 退款进度查询接口。"""
        return await self._get_json(f"/api/orders/{order_no}/refunds")

    async def apply_refund(self, order_no: str, reason_code: str, request_id: str) -> dict:
        """提交 ID-Only 退款申请，网络超时和业务失败均不重放。"""
        return await self._send_json(
            "POST",
            "/api/refunds",
            {"orderNo": order_no, "reasonCode": reason_code, "requestId": request_id},
        )

    async def create_review(
        self,
        trace_id: str,
        tool_call_id: str | None,
        reason_code: str,
        order_no: str | None,
        tool_name: str,
        message: str,
    ) -> dict:
        """创建通用人工复核，利用 Java 确定性 ticket_no 保证幂等。"""
        return await self._send_json(
            "POST",
            "/api/approval-tickets/reviews",
            {
                "traceId": trace_id,
                "toolCallId": tool_call_id,
                "reasonCode": reason_code,
                "orderNo": order_no,
                "toolName": tool_name,
                "message": message,
            },
        )

    async def _send_json(self, method: str, path: str, payload: dict) -> dict:
        """发送受控请求，仅 401 认证失败时刷新后重放一次。"""
        response = await self._request(method, path, json=payload)
        if response.status_code == 401 and not self._settings.core_api_access_token.get_secret_value():
            self._expires_at = 0.0
            await self._refresh_token()
            response = await self._request(method, path, json=payload, force_refresh=True)
        if response.is_error:
            self._raise_core_error(response)
        return response.json()
    async def _get_json(self, path: str) -> dict:
        """执行只读 GET，必要时刷新认证后重试一次。"""
        response = await self._request("GET", path)
        if response.status_code == 401 and not self._settings.core_api_access_token.get_secret_value():
            # 静态 Token 不可自行刷新；用户登录方式仅在 401 时重新登录一次。
            self._expires_at = 0.0
            await self._refresh_token()
            response = await self._request("GET", path, force_refresh=True)
        if response.is_error:
            self._raise_core_error(response)
        return response.json()

    async def _request(self, method: str, path: str, json: dict | None = None, force_refresh: bool = False) -> httpx.Response:
        """携带当前访问令牌调用 Java 接口。"""
        token = await self._get_token(force_refresh=force_refresh)
        try:
            return await self._client.request(
                method,
                path,
                headers={"Authorization": f"Bearer {token}"},
                json=json,
            )
        except httpx.HTTPError as exception:
            raise CoreApiUnavailableError("Core API is unavailable") from exception

    async def _get_token(self, force_refresh: bool = False) -> str:
        """返回有效缓存令牌，缺失或过期时刷新。"""
        if not force_refresh and self._access_token and time.monotonic() < self._expires_at:
            return self._access_token
        await self._refresh_token()
        if not self._access_token:
            raise CoreApiUnavailableError("Core API authentication is not configured")
        return self._access_token

    async def _refresh_token(self) -> None:
        """通过 Java 登录刷新令牌，并用锁避免并发重复登录。"""
        async with self._auth_lock:
            if self._access_token and time.monotonic() < self._expires_at:
                return
            username = self._settings.core_api_username
            password = self._settings.core_api_password.get_secret_value()
            if not username or not password:
                raise CoreApiUnavailableError("Core API authentication is not configured")
            try:
                response = await self._client.post(
                    "/api/auth/login",
                    json={"username": username, "password": password},
                )
            except httpx.HTTPError as exception:
                raise CoreApiUnavailableError("Core API login is unavailable") from exception
            if response.is_error:
                self._raise_core_error(response)
            payload = response.json()
            self._access_token = payload["accessToken"]
            # 提前 30 秒刷新，避免请求恰好落在令牌过期边界。
            self._expires_at = time.monotonic() + max(int(payload["expiresIn"]) - 30, 1)

    @staticmethod
    def _raise_core_error(response: httpx.Response) -> None:
        """将 Java HTTP 错误转换为内部可控异常。"""
        try:
            payload = response.json()
        except ValueError as exception:
            raise CoreApiUnavailableError("Core API returned a non-JSON error") from exception
        raise CoreApiError(response.status_code, payload)
