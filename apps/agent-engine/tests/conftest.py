from fastapi.testclient import TestClient
import pytest

from agent_engine.fastpath.errors import CoreApiError, CoreApiUnavailableError
from agent_engine.main import app, get_core_api_gateway


class FakeGateway:
    """记录 Fast Path 实际调用的 Java 只读方法。"""

    def __init__(self):
        """初始化演示响应、调用记录和可选异常。"""
        self.calls = []
        self.order = {"orderNo": "AF-DEMO-10001", "status": "COMPLETED"}
        self.refunds = {"orderNo": "AF-DEMO-10001", "refunds": []}
        self.error = None

    async def get_order(self, order_no: str) -> dict:
        """记录订单查询并返回演示结果或预设异常。"""
        self.calls.append(("ORDER_STATUS", order_no))
        if self.error:
            raise self.error
        return self.order

    async def get_refunds(self, order_no: str) -> dict:
        """记录退款进度查询并返回演示结果或预设异常。"""
        self.calls.append(("REFUND_PROGRESS", order_no))
        if self.error:
            raise self.error
        return self.refunds


@pytest.fixture
def fake_gateway():
    """提供每个测试独立的只读网关替身。"""
    return FakeGateway()


@pytest.fixture
def client(fake_gateway):
    """通过依赖覆盖启动 FastAPI 测试客户端。"""
    app.dependency_overrides[get_core_api_gateway] = lambda: fake_gateway
    with TestClient(app) as test_client:
        yield test_client
    app.dependency_overrides.clear()
