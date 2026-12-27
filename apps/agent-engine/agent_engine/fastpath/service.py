from agent_engine.fastpath.core_api import CoreApiGateway
from agent_engine.fastpath.schemas import FastPathQuery


class FastPathService:
    """仅按确定性 intent 调用 Java 只读接口，不经过 LLM 或 ReAct。"""

    def __init__(self, gateway: CoreApiGateway):
        """注入只读 Java 网关，不引入 LLM 或写工具。"""
        self._gateway = gateway

    async def query(self, request: FastPathQuery) -> dict:
        """根据明确的查询意图调用对应 Java 只读接口。"""
        if request.intent == "ORDER_STATUS":
            return await self._gateway.get_order(request.order_no)
        if request.intent == "REFUND_PROGRESS":
            return await self._gateway.get_refunds(request.order_no)
        raise ValueError(f"Unsupported Fast Path intent: {request.intent}")
