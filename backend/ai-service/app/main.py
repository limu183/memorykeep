from fastapi import FastAPI

from app.routers import embed, extract, graphrag

app = FastAPI(
    title="Memory AI Service",
    version="0.1.0",
    description="Embedding 与 LLM 实体抽取服务（无状态，仅供内网 Java Core 调用）",
)

app.include_router(embed.router)
app.include_router(extract.router)
app.include_router(graphrag.router)


@app.get("/healthz")
def healthz() -> dict:
    return {"status": "ok"}
