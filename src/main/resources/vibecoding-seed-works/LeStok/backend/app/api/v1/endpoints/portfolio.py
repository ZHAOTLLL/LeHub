from fastapi import APIRouter, Depends
from sqlmodel import Session, select

from app.agents.workflows import build_portfolio_plan
from app.db.models import Holding
from app.db.session import get_session
from app.schemas import HoldingCreate, HoldingRead, PortfolioResponse
from app.services.reporting import DISCLAIMER

router = APIRouter(prefix="/portfolio")


@router.get("", response_model=PortfolioResponse)
def get_portfolio(session: Session = Depends(get_session)) -> PortfolioResponse:
    holdings = session.exec(select(Holding)).all()
    _, watchlist, planner_preview, runtime = build_portfolio_plan(session, risk_profile="balanced")
    if not holdings:
        runtime.warnings.append("当前还没有录入持仓，规划预览会以观察仓位和风控框架为主。")
    return PortfolioResponse(
        holdings=[HoldingRead.model_validate(item, from_attributes=True) for item in holdings],
        watchlist=watchlist,
        planner_preview=planner_preview,
        runtime=runtime,
        disclaimer=DISCLAIMER,
    )


@router.post("/holdings", response_model=HoldingRead)
def add_holding(payload: HoldingCreate, session: Session = Depends(get_session)) -> HoldingRead:
    holding = Holding(**payload.model_dump())
    session.add(holding)
    session.commit()
    session.refresh(holding)
    return HoldingRead.model_validate(holding, from_attributes=True)
