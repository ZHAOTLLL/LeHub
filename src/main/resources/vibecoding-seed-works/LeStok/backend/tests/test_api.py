from fastapi.testclient import TestClient

from app.db.session import init_db
from app.main import app


init_db()
client = TestClient(app)


def test_health() -> None:
    response = client.get("/api/v1/health")
    assert response.status_code == 200
    assert response.json()["status"] == "ok"


def test_system_status() -> None:
    response = client.get("/api/v1/system/status")
    assert response.status_code == 200
    payload = response.json()
    assert "supported_industries" in payload
    assert payload["market_provider"] in {"akshare", "snapshot", "demo"}
    assert payload["runtime_mode"] in {"live_ready", "degraded"}
    assert "warnings" in payload


def test_research() -> None:
    response = client.post(
        "/api/v1/research",
        json={
            "query": "帮我分析宁德时代短期计划",
            "symbol": "300750.SZ",
            "risk_profile": "balanced",
            "include_trade_plan": True,
        },
    )
    assert response.status_code == 200
    payload = response.json()
    assert payload["task_mode"] in {"planner", "research"}
    assert len(payload["facts"]["items"]) > 0
    assert "runtime" in payload
    assert "llm_status" in payload["runtime"]
    assert "degraded" in payload["runtime"]
    assert "knowledge_update_status" in payload["runtime"]
    assert "execution_trace" in payload
    assert len(payload["execution_trace"]) >= 4


def test_screener() -> None:
    response = client.post(
        "/api/v1/screener",
        json={"query": "帮我筛选 3 只高成长且估值不要太贵的新能源股票"},
    )
    assert response.status_code == 200
    payload = response.json()
    assert "summary" in payload
    assert "optimized_query" in payload
    assert "runtime" in payload
    assert payload["runtime"]["llm_status"] in {"ok", "fallback"}
    assert "degraded" in payload["runtime"]


def test_portfolio() -> None:
    response = client.get("/api/v1/portfolio")
    assert response.status_code == 200
    payload = response.json()
    assert "holdings" in payload
    assert "watchlist" in payload
    assert "runtime" in payload
    assert "degraded" in payload["runtime"]


def test_stock_query() -> None:
    response = client.get("/api/v1/stocks", params={"keyword": "宁德", "limit": 5})
    assert response.status_code == 200
    payload = response.json()
    assert payload["total"] >= 1
    assert payload["results"][0]["symbol"] == "300750.SZ"


def test_stock_detail() -> None:
    response = client.get("/api/v1/stocks/300750.SZ")
    assert response.status_code == 200
    payload = response.json()
    assert payload["symbol"] == "300750.SZ"
    assert "quote" in payload
    assert "runtime" in payload
