import asyncio
import json

from agent_engine.config import Settings
from agent_engine.rag.embeddings import EmbeddingClient
from agent_engine.rag.repository import PostgresPolicyRepository


async def main() -> None:
    """为缺少向量的政策片段生成并写入 embedding，只输出数量和维度。"""
    settings = Settings()
    repository = PostgresPolicyRepository(settings)
    embedding_client = EmbeddingClient(settings)
    try:
        chunks = await repository.list_without_embedding(limit=100)
        for chunk in chunks:
            vector = await embedding_client.embed(f"{chunk.title}\n{chunk.content}")
            await repository.update_embedding(chunk.id, vector)
        print(json.dumps({"embedded_chunks": len(chunks), "dimension": settings.openai_embedding_dimension}))
    finally:
        await embedding_client.close()
        await repository.close()


if __name__ == "__main__":
    asyncio.run(main())
