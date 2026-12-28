class HarnessError(Exception):
    """Harness 基础设施或审计执行失败。"""


class ToolExecutionError(HarnessError):
    """底层工具执行失败。"""
