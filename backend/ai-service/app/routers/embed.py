from fastapi import APIRouter, HTTPException
from pydantic import BaseModel
from openai import OpenAI

from app.config import get_settings

router = APIRouter(prefix="/embed", tags=["embed"])


class EmbedRequest(BaseModel):
    texts: list[str]


class EmbedResponse(BaseModel):
    vectors: list[list[float]]
    model: str
    dimension: int


@router.post("", response_model=EmbedResponse)
def embed(req: EmbedRequest) -> EmbedResponse:
    """文本向量化。Java 侧经 Resilience4j 熔断调用，失败时跳过向量检索路。"""
    if not req.texts:
        raise HTTPException(status_code=400, detail="texts 不能为空")

    settings = get_settings()
    try:
        client = OpenAI(api_key=settings.llm_api_key, base_url=settings.llm_base_url)
        resp = client.embeddings.create(model=settings.embed_model, input=req.texts)
        vectors = [d.embedding for d in resp.data]
    except Exception as e:  # noqa: BLE001 - 统一转为 502 供上游熔断
        raise HTTPException(status_code=502, detail=f"Embedding 上游调用失败: {e}") from e

    return EmbedResponse(vectors=vectors, model=settings.embed_model, dimension=len(vectors[0]))
