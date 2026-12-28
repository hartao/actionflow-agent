import asyncio
import platform

if platform.system() == "Windows":
    # 必须在 Uvicorn 创建事件循环前设置，否则 psycopg 异步连接无法运行。
    asyncio.set_event_loop_policy(asyncio.WindowsSelectorEventLoopPolicy())

import uvicorn


def main() -> None:
    """使用兼容 psycopg 的事件循环策略启动 FastAPI。"""
    uvicorn.run("agent_engine.main:app", host="127.0.0.1", port=8000, reload=False, loop="asyncio:SelectorEventLoop")


if __name__ == "__main__":
    main()
