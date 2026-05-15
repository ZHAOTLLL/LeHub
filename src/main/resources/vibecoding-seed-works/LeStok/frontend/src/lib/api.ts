import axios from "axios";

export const api = axios.create({
  baseURL: import.meta.env.VITE_API_BASE_URL ?? "http://127.0.0.1:18001/api/v1",
});

export type ResearchRequest = {
  query: string;
  symbol?: string;
  industry_hint?: string;
  risk_profile: "conservative" | "balanced" | "aggressive" | "ultra_short";
  include_trade_plan: boolean;
};

export async function fetchSystemStatus() {
  const { data } = await api.get("/system/status");
  return data;
}

export async function submitResearch(payload: ResearchRequest) {
  const { data } = await api.post("/research", payload);
  return data;
}

export async function fetchPortfolio() {
  const { data } = await api.get("/portfolio");
  return data;
}

export async function addHolding(payload: {
  symbol: string;
  name: string;
  cost_price: number;
  quantity: number;
  weight_pct: number;
  note?: string;
}) {
  const { data } = await api.post("/portfolio/holdings", payload);
  return data;
}

export async function submitScreener(payload: {
  query?: string;
  min_roe?: number;
  max_pe?: number;
  min_revenue_growth?: number;
  min_market_cap?: number;
  industries?: string[];
  limit?: number;
}) {
  const { data } = await api.post("/screener", payload);
  return data;
}

export async function fetchStocks(params?: {
  keyword?: string;
  industry?: string;
  limit?: number;
}) {
  const { data } = await api.get("/stocks", { params });
  return data;
}

export async function fetchStockDetail(symbol: string) {
  const { data } = await api.get(`/stocks/${symbol}`);
  return data;
}
