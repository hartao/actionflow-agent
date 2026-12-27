from contextlib import asynccontextmanager

from fastapi import Depends, FastAPI, Request
from fastapi.responses import JSONResponse

from agent_engine.config import Settings
from agent_engine.fastpath.core_api import CoreApiClient, CoreApiGateway
from agent_engine.fastpath.errors import CoreApiError, CoreApiUnavailableError
from agent_engine.fastpath.schemas import FastPathQuery
from agent_engine.fastpath.service import FastPathService


@asynccontextmanager
async def lifespan(app: FastAPI):
    """创建并关闭共享 Java HTTP 客户端。"""
    gateway = CoreApiClient(Settings())
    app.state.core_api_gateway = gateway
    yield
    await gateway.close()


app = FastAPI(title="ActionFlow Agent Engine", lifespan=lifespan)


def get_core_api_gateway(request: Request) -> CoreApiGateway:
    """从应用状态取得只读 Java 客户端，便于测试替换。"""
    return request.app.state.core_api_gateway


@app.get("/health")
async def health() -> dict:
    """返回 Python 编排服务健康状态。"""
    return {"status": "UP", "service": "agent-engine"}


@app.post("/api/fast-path/query")
async def fast_path_query(
    query: FastPathQuery,
    gateway: CoreApiGateway = Depends(get_core_api_gateway),
) -> dict:
    """处理确定性订单或退款进度查询，不进入 Agent 循环。"""
    return await FastPathService(gateway).query(query)


@app.exception_handler(CoreApiError)
async def handle_core_api_error(_: Request, exception: CoreApiError) -> JSONResponse:
    """透传 Java 已脱敏的业务错误。"""
    return JSONResponse(status_code=exception.status_code, content=exception.payload)


@app.exception_handler(CoreApiUnavailableError)
async def handle_core_api_unavailable(_: Request, __: CoreApiUnavailableError) -> JSONResponse:
    """Java 不可用时返回统一且不泄露内部配置的 503。"""
    return JSONResponse(
        status_code=503,
        content={"code": "CORE_API_UNAVAILABLE", "message": "Core API is unavailable"},
    )
