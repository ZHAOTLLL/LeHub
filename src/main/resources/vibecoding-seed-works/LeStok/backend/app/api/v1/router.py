from fastapi import APIRouter

from app.api.v1.endpoints import health, portfolio, research, screener, stocks, system

api_router = APIRouter()
api_router.include_router(health.router, tags=["health"])
api_router.include_router(research.router, tags=["research"])
api_router.include_router(portfolio.router, tags=["portfolio"])
api_router.include_router(screener.router, tags=["screener"])
api_router.include_router(stocks.router, tags=["stocks"])
api_router.include_router(system.router, tags=["system"])
