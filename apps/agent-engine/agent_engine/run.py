import asyncio
import os
import platform

if platform.system() == "Windows":
    # 必须在 Uvicorn 创建事件循环前设置，否则 psycopg 异步连接无法运行。
    asyncio.set_event_loop_policy(asyncio.WindowsSelectorEventLoopPolicy())

import uvicorn


def main() -> None:
    """使用兼容 psycopg 的事件循环策略启动 FastAPI。"""
    # 本地默认只允许回环访问；生产容器通过 AGENT_ENGINE_HOST=0.0.0.0 允许 Java 容器调用。
    host = os.getenv("AGENT_ENGINE_HOST", "127.0.0.1")
    port = int(os.getenv("AGENT_ENGINE_PORT", "8000"))
    uvicorn.run("agent_engine.main:app", host=host, port=port, reload=False, loop="asyncio:SelectorEventLoop")


if __name__ == "__main__":
    main()
