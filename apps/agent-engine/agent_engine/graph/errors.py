class AgentCheckpointNotFoundError(Exception):
    """指定 threadId 没有可恢复的 LangGraph 检查点。"""
