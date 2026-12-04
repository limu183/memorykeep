import json

from fastapi import APIRouter, HTTPException
from openai import OpenAI
from pydantic import BaseModel, ConfigDict, Field

from app.config import get_settings

router = APIRouter(prefix="/extract", tags=["extract"])

SYSTEM_PROMPT = """你是一个记忆抽取引擎。从给定文本中抽取实体与三元组关系，并生成摘要。
严格输出 JSON（不要输出任何其他文字、不要使用 markdown 代码块），结构如下：
{"entities": [{"name": "实体名", "type": "PERSON|ORG|LOCATION|TIME|CONCEPT|EVENT|OTHER"}],
 "triples": [{"subject": "主体", "predicate": "关系", "object": "客体", "occurred_at": "时间锚点，无法判断则为 null"}],
 "summary": "不超过200字的摘要"}
若文本无明显三元组关系，对应数组输出空数组。"""


class Entity(BaseModel):
    name: str
    type: str = "OTHER"


class Triple(BaseModel):
    model_config = ConfigDict(populate_by_name=True)

    subject: str
    predicate: str
    object_: str = Field(alias="object")
    occurred_at: str | None = None


class ExtractRequest(BaseModel):
    text: str
    hint: str | None = None


class ExtractResponse(BaseModel):
    entities: list[Entity] = []
    triples: list[Triple] = []
    summary: str | None = None


def _parse_json(raw: str) -> dict:
    """宽松解析模型输出：剥掉代码块围栏、截取最外层 JSON 对象。"""
    text = raw.strip()
    if text.startswith("```"):
        text = text.strip("`").lstrip()
        if text.startswith("json"):
            text = text[4:]
    start, end = text.find("{"), text.rfind("}")
    if start >= 0 and end > start:
        text = text[start : end + 1]
    return json.loads(text)


@router.post("", response_model=ExtractResponse)
def extract(req: ExtractRequest) -> ExtractResponse:
    """LLM 实体关系三元组抽取。Java 侧经 Resilience4j 熔断调用。"""
    settings = get_settings()
    user_content = req.text + (f"\n\n领域提示：{req.hint}" if req.hint else "")

    try:
        client = OpenAI(api_key=settings.llm_api_key, base_url=settings.llm_base_url)
        resp = client.chat.completions.create(
            model=settings.chat_model,
            messages=[
                {"role": "system", "content": SYSTEM_PROMPT},
                {"role": "user", "content": user_content},
            ],
            temperature=0,
        )
        raw = resp.choices[0].message.content or "{}"
        data = _parse_json(raw)
    except Exception as e:  # noqa: BLE001 - 统一转为 502 供上游熔断
        raise HTTPException(status_code=502, detail=f"LLM 调用失败: {e}") from e

    try:
        return ExtractResponse.model_validate(data)
    except Exception:
        # 模型输出结构异常时降级返回摘要，避免 Java 侧任务整体失败
        summary = data.get("summary") if isinstance(data, dict) else None
        return ExtractResponse(summary=summary if isinstance(summary, str) else None)
