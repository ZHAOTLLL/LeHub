from fastapi import APIRouter

from app.agents.workflows import run_screener
from app.schemas import ScreenerRequest, ScreenerResponse
from app.services.reporting import DISCLAIMER

router = APIRouter()


@router.post("/screener", response_model=ScreenerResponse)
def create_screener(payload: ScreenerRequest) -> ScreenerResponse:
    screener_payload = run_screener(payload)
    return ScreenerResponse(
        summary=screener_payload["summary"],
        optimized_query=screener_payload["optimized_query"],
        results=screener_payload["results"],
        runtime=screener_payload["runtime"],
        execution_trace=screener_payload["execution_trace"],
        disclaimer=DISCLAIMER,
    )
