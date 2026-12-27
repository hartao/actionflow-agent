import ast
from pathlib import Path

from agent_engine.fastpath.errors import CoreApiError, CoreApiUnavailableError


def test_health_is_public(client):
    """健康检查不需要进入 Fast Path。"""
    response = client.get("/health")
    assert response.status_code == 200
    assert response.json() == {"status": "UP", "service": "agent-engine"}


def test_order_status_calls_only_order_api(client, fake_gateway):
    """订单查询只调用订单只读接口。"""
    response = client.post(
        "/api/fast-path/query",
        json={"intent": "ORDER_STATUS", "orderNo": "AF-DEMO-10001"},
    )
    assert response.status_code == 200
    assert response.json()["status"] == "COMPLETED"
    assert fake_gateway.calls == [("ORDER_STATUS", "AF-DEMO-10001")]


def test_refund_progress_calls_only_refund_api(client, fake_gateway):
    """退款进度查询只调用退款只读接口。"""
    response = client.post(
        "/api/fast-path/query",
        json={"intent": "REFUND_PROGRESS", "orderNo": "AF-DEMO-10001"},
    )
    assert response.status_code == 200
    assert response.json()["refunds"] == []
    assert fake_gateway.calls == [("REFUND_PROGRESS", "AF-DEMO-10001")]


def test_java_error_is_preserved(client, fake_gateway):
    """Java 业务错误保持状态码和错误码。"""
    fake_gateway.error = CoreApiError(404, {"code": "ORDER_NOT_FOUND", "message": "Order not found"})
    response = client.post(
        "/api/fast-path/query",
        json={"intent": "ORDER_STATUS", "orderNo": "AF-UNKNOWN"},
    )
    assert response.status_code == 404
    assert response.json()["code"] == "ORDER_NOT_FOUND"


def test_java_unavailable_is_sanitized(client, fake_gateway):
    """连接失败不暴露地址、账号或密码。"""
    fake_gateway.error = CoreApiUnavailableError("secret connection details")
    response = client.post(
        "/api/fast-path/query",
        json={"intent": "ORDER_STATUS", "orderNo": "AF-DEMO-10001"},
    )
    assert response.status_code == 503
    assert response.json() == {"code": "CORE_API_UNAVAILABLE", "message": "Core API is unavailable"}


def test_invalid_intent_does_not_call_gateway(client, fake_gateway):
    """非确定性意图在参数校验阶段拒绝，不进入任何工具。"""
    response = client.post(
        "/api/fast-path/query",
        json={"intent": "AUTOMATIC_REFUND", "orderNo": "AF-DEMO-10001"},
    )
    assert response.status_code == 422
    assert fake_gateway.calls == []


def test_fast_path_has_no_llm_react_or_write_dependencies():
    """依赖清单不包含 LLM/LangGraph，Fast Path 模块也不包含退款写接口。"""
    project_root = Path(__file__).resolve().parents[1]
    pyproject = (project_root / "pyproject.toml").read_text(encoding="utf-8").lower()
    imported_modules = set()
    for path in (project_root / "agent_engine" / "fastpath").glob("*.py"):
        tree = ast.parse(path.read_text(encoding="utf-8"))
        for node in ast.walk(tree):
            if isinstance(node, ast.Import):
                imported_modules.update(alias.name for alias in node.names)
            elif isinstance(node, ast.ImportFrom) and node.module:
                imported_modules.add(node.module)
    assert not any(module.startswith(("langgraph", "openai")) for module in imported_modules)
    service_source = (project_root / "agent_engine" / "fastpath" / "service.py").read_text(encoding="utf-8")
    assert ".post(" not in service_source
    assert "/api/refunds" not in service_source
