from typing import Literal

from pydantic import BaseModel, Field


class FastPathQuery(BaseModel):
    """确定性只读查询请求。"""

    intent: Literal["ORDER_STATUS", "REFUND_PROGRESS"]
    order_no: str = Field(alias="orderNo", min_length=1, max_length=64, pattern=r"^\S+$")

    model_config = {"populate_by_name": True}
