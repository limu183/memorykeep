import json

from fastapi import APIRouter, HTTPException
from openai import OpenAI
from pydantic import BaseModel, ConfigDict, Field

from app.config import get_settings

router = APIRouter(prefix="/graphrag", tags=["graphrag"])

SYSTEM_PROMPT = """你是 GraphRAG 构建引擎。对给定长文本做全局分析：
1. 抽取核心实体与关系三元组（覆盖全局主题，不止局部细节）；
2. 生成面向检索召回的全局摘要（包含关键事实、实体角色、时间线）。
严格输出 JSON（不要输出任何其他文字、不要使用 markdown 代码块），结构如下：
{"entities": [{"name": "实体名", "type": "PERSON|ORG|LOCATION|TIME|CONCEPT|EVENT|OTHER"}],
 "triples": [{"subject": "主体", "predicate": "关系", "object": "客体", "occurred_at": "时间锚点，无法判断则为 null"}],
 "summary": "不超过300字的全局摘要"}
"""


class GraphRagEntity(BaseModel):
    name: str
    type: str = "OTHER"


class GraphRagTriple(BaseModel):
    model_config = ConfigDict(populate_by_name=True)

    subject: str
    predicate: str
    object_: str = Field(alias="object")
    occurred_at: str | None = None


class GraphRagRequest(BaseModel):
    text: str


class GraphRagResponse(BaseModel):
    entities: list[GraphRagEntity] = []
    triples: list[GraphRagTriple] = []
    summary: str | None = None


def _parse_json(raw: str) -> dict:
    text = raw.strip()
    if text.startswith("```"):
        text = text.strip("`").lstrip()
        if text.startswith("json"):
            text = text[4:]
    start, end = text.find("{"), text.rfind("}")
    if start >= 0 and end > start:
        text = text[start : end + 1]
    return json.loads(text)


@router.post("", response_model=GraphRagResponse)
def graphrag(req: GraphRagRequest) -> GraphRagResponse:
    """GraphRAG 构建：全局摘要 + 实体三元组（重任务，Java 侧低并发队列调用）。"""
    settings = get_settings()
    try:
        client = OpenAI(api_key=settings.llm_api_key, base_url=settings.llm_base_url)
        resp = client.chat.completions.create(
            model=settings.chat_model,
            messages=[
                {"role": "system", "content": SYSTEM_PROMPT},
                {"role": "user", "content": req.text},
            ],
            temperature=0,
        )
        raw = resp.choices[0].message.content or "{}"
        data = _parse_json(raw)
    except Exception as e:  # noqa: BLE001 - 统一转为 502 供上游熔断
        raise HTTPException(status_code=502, detail=f"LLM 调用失败: {e}") from e

    try:
        return GraphRagResponse.model_validate(data)
    except Exception:
        summary = data.get("summary") if isinstance(data, dict) else None
        return GraphRagResponse(summary=summary if isinstance(summary, str) else None)
