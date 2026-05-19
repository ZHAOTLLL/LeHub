from fastapi import APIRouter, Depends

from app.agents.workflows import SUPPORTED_INDUSTRIES
from app.core.config import Settings, get_settings
from app.providers.llm import build_llm_provider
from app.schemas import SystemStatusResponse
from app.services.rag import RAGService
from app.services.reporting import DISCLAIMER

router = APIRouter(prefix="/system")


@router.get("/status", response_model=SystemStatusResponse)
def get_system_status(settings: Settings = Depends(get_settings)) -> SystemStatusResponse:
    rag_stats = RAGService().stats()
    llm_provider = build_llm_provider()
    warnings: list[str] = []
    runtime_mode = "live_ready"
    if settings.llm_provider == "ark" and not settings.ark_api_key:
        warnings.append("已选择 Ark，但当前未配置 `ARK_API_KEY`，研究回答会降级到无模型路径。")
        runtime_mode = "degraded"
    if settings.market_data_provider == "demo":
        warnings.append("当前行情 Provider 显式指向 demo，仅适合开发或测试。")
        runtime_mode = "degraded"
    if settings.news_data_provider == "demo":
        warnings.append("当前新闻 Provider 显式指向 demo，仅适合开发或测试。")
        runtime_mode = "degraded"
    knowledge_base_status = [
        {
            "industry": industry,
            "status": "ready",
            "mode": "rag_plus_file_fallback",
            "document_count": rag_stats["total_documents"] if industry == "technology" else max(1, rag_stats["total_documents"] // max(1, len(SUPPORTED_INDUSTRIES))),
        }
        for industry in SUPPORTED_INDUSTRIES.keys()
    ]
    return SystemStatusResponse(
        demo_mode=settings.demo_mode,
        llm_provider=getattr(llm_provider, "provider_name", settings.llm_provider),
        market_provider=settings.market_data_provider,
        news_provider=settings.news_data_provider,
        vector_store_provider=settings.vector_store_provider,
        runtime_mode=runtime_mode,
        knowledge_base_status=knowledge_base_status,
        supported_industries=list(SUPPORTED_INDUSTRIES.keys()),
        warnings=warnings,
        disclaimer=DISCLAIMER,
    )
