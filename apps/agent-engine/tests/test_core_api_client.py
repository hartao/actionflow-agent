import httpx
import respx

from agent_engine.config import Settings
from agent_engine.fastpath.core_api import CoreApiClient


def settings() -> Settings:
    """返回使用模拟 Java 地址和账号的测试配置。"""
    return Settings(
        core_api_base_url="http://core.test",
        core_api_username="service-user",
        core_api_password="service-password",
    )


@respx.mock
async def test_token_is_cached_between_reads():
    """短期 JWT 未过期时复用，避免每次查询都重新登录。"""
    login = respx.post("http://core.test/api/auth/login").mock(
        return_value=httpx.Response(200, json={"accessToken": "token-1", "expiresIn": 900})
    )
    respx.get("http://core.test/api/orders/AF-DEMO-10001").mock(
        return_value=httpx.Response(200, json={"orderNo": "AF-DEMO-10001"})
    )
    client = CoreApiClient(settings())
    try:
        await client.get_order("AF-DEMO-10001")
        await client.get_order("AF-DEMO-10001")
        assert login.call_count == 1
    finally:
        await client.close()


@respx.mock
async def test_expired_token_is_refreshed_once_on_401():
    """401 时只刷新一次认证，不重试业务写操作。"""
    login = respx.post("http://core.test/api/auth/login").mock(
        side_effect=[
            httpx.Response(200, json={"accessToken": "token-1", "expiresIn": 900}),
            httpx.Response(200, json={"accessToken": "token-2", "expiresIn": 900}),
        ]
    )
    order = respx.get("http://core.test/api/orders/AF-DEMO-10001").mock(
        side_effect=[
            httpx.Response(401, json={"code": "UNAUTHORIZED", "message": "Expired"}),
            httpx.Response(200, json={"orderNo": "AF-DEMO-10001"}),
        ]
    )
    client = CoreApiClient(settings())
    try:
        result = await client.get_order("AF-DEMO-10001")
        assert result["orderNo"] == "AF-DEMO-10001"
        assert login.call_count == 2
        assert order.call_count == 2
    finally:
        await client.close()
