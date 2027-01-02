FROM python:3.11-slim

ENV PYTHONUNBUFFERED=1 \
    PYTHONDONTWRITEBYTECODE=1 \
    UV_LINK_MODE=copy \
    PATH="/app/.venv/bin:${PATH}"

WORKDIR /app
RUN pip install --no-cache-dir uv==0.14.0

# 先复制锁文件安装依赖，利用 Docker 层缓存；生产镜像不包含测试依赖。
COPY apps/agent-engine/pyproject.toml apps/agent-engine/uv.lock ./
RUN uv sync --no-dev --no-install-project

COPY apps/agent-engine/agent_engine ./agent_engine
COPY apps/agent-engine/harness ./harness
RUN uv sync --no-dev \
    && useradd --system --uid 10001 --create-home actionflow \
    && chown -R actionflow:actionflow /app

USER actionflow
EXPOSE 8000
CMD ["python", "-m", "agent_engine.run"]
