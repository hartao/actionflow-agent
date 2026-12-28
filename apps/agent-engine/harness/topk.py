from dataclasses import dataclass


@dataclass(frozen=True)
class ToolDescriptor:
    """工具意图、关键词、白名单和必需场景元数据。"""

    name: str
    description: str
    intents: frozenset[str]
    keywords: tuple[str, ...]
    agent_allowed: bool
    read_only: bool
    base_score: float = 0.0


@dataclass(frozen=True)
class SelectedTool:
    """Top-K 选中的工具及是否强制保留。"""

    name: str
    score: float
    required: bool


@dataclass(frozen=True)
class ToolSelection:
    """工具选择结果、强制工具、截断标识和候选数量。"""

    intent: str
    tools: tuple[SelectedTool, ...]
    required_tools: tuple[str, ...]
    truncated: bool
    candidates_considered: int


class ToolSelector:
    """按意图和关键词排序工具，并始终保留权限与人工兜底。"""

    _REQUIRED = {
        "ORDER_STATUS": frozenset({"order.get"}),
        "REFUND_PROGRESS": frozenset({"refund.progress"}),
        "POLICY_QUESTION": frozenset({"policy.search"}),
        "REFUND_REQUEST": frozenset({"policy.search", "approval.review"}),
        "REVIEW_REQUIRED": frozenset({"approval.review"}),
    }

    def __init__(self, descriptors: tuple[ToolDescriptor, ...] | None = None):
        """初始化工具目录，未提供时使用受控默认目录。"""
        self._descriptors = descriptors or DEFAULT_TOOLS

    def select(self, intent: str, query: str, top_k: int = 3, allowed_tools: set[str] | None = None) -> ToolSelection:
        """按 Top-K 选择候选工具，强制工具数量可超过 top_k 以避免降级失效。"""
        if intent not in self._REQUIRED:
            raise ValueError(f"Unsupported tool selection intent: {intent}")
        if top_k <= 0:
            raise ValueError("top_k must be positive")
        required = self._REQUIRED[intent]
        available = [
            descriptor for descriptor in self._descriptors
            if descriptor.agent_allowed and (allowed_tools is None or descriptor.name in allowed_tools)
        ]
        ranked = sorted(
            available,
            key=lambda descriptor: (
                descriptor.name not in required,
                -self._score(descriptor, intent, query),
                descriptor.name,
            ),
        )
        selected = ranked[:max(top_k, len(required))]
        selected_names = {tool.name for tool in selected}
        return ToolSelection(
            intent=intent,
            tools=tuple(
                SelectedTool(tool.name, self._score(tool, intent, query), tool.name in required)
                for tool in selected
            ),
            required_tools=tuple(tool.name for tool in self._descriptors if tool.name in required and tool.name in selected_names),
            truncated=len(selected) < len(available),
            candidates_considered=len(available),
        )

    @staticmethod
    def _score(descriptor: ToolDescriptor, intent: str, query: str) -> float:
        """只给候选排序，分数不能改变 agent_allowed 或强制工具集合。"""
        score = descriptor.base_score + (4.0 if intent in descriptor.intents else 0.0)
        normalized_query = query.lower()
        score += sum(1 for keyword in descriptor.keywords if keyword.lower() in normalized_query)
        if descriptor.read_only:
            score += 0.25
        return score


DEFAULT_TOOLS = (
    ToolDescriptor("order.get", "查询订单状态", frozenset({"ORDER_STATUS", "REFUND_PROGRESS"}), ("订单", "状态", "order"), True, True, 1.0),
    ToolDescriptor("refund.progress", "查询退款进度", frozenset({"REFUND_PROGRESS"}), ("退款进度", "退款状态", "refund"), True, True, 1.0),
    ToolDescriptor("policy.search", "检索政策片段", frozenset({"POLICY_QUESTION", "REFUND_REQUEST", "REVIEW_REQUIRED"}), ("政策", "七天", "退货", "退款", "refund"), True, True, 1.0),
    ToolDescriptor("refund.apply", "提交退款申请", frozenset({"REFUND_REQUEST"}), ("退款", "申请", "refund"), True, False, 0.0),
    ToolDescriptor("approval.review", "创建人工复核", frozenset({"REFUND_REQUEST", "REVIEW_REQUIRED"}), ("人工", "复核", "失败", "低置信度"), True, False, 2.0),
    ToolDescriptor("approval.decide", "人工审批决定", frozenset({"REVIEW_REQUIRED"}), ("批准", "拒绝", "审批"), False, False, 0.0),
)
