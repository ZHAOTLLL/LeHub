import { useMemo, useState } from "react";
import { useMutation } from "@tanstack/react-query";
import { fetchStockDetail, fetchStocks } from "../lib/api";
import { TrendChart } from "../components/charts/TrendChart";

type StockQueryItem = {
  symbol: string;
  name: string;
  industry: string;
  match_reason: string;
  quote: {
    price: number;
    change_pct: number;
    market_cap: number;
    pe?: number;
    roe?: number;
    revenue_growth?: number;
    price_series: number[];
  };
};

type StockDetail = {
  symbol: string;
  name: string;
  industry: string;
  quote: StockQueryItem["quote"];
  recent_news: Array<{
    title: string;
    source_type: string;
    summary: string;
    timestamp: string;
  }>;
};

export function Stocks() {
  const [keyword, setKeyword] = useState("宁德");
  const [industry, setIndustry] = useState("");
  const [selectedSymbol, setSelectedSymbol] = useState<string | null>(null);

  const searchMutation = useMutation({
    mutationFn: fetchStocks,
    onSuccess: (data) => {
      const firstSymbol = data.results?.[0]?.symbol;
      if (firstSymbol) {
        setSelectedSymbol(firstSymbol);
        detailMutation.mutate(firstSymbol);
      }
    },
  });

  const detailMutation = useMutation({
    mutationFn: fetchStockDetail,
  });

  const selectedItem = useMemo(() => {
    if (!selectedSymbol) return null;
    return (searchMutation.data?.results ?? []).find((item: StockQueryItem) => item.symbol === selectedSymbol) ?? null;
  }, [searchMutation.data?.results, selectedSymbol]);

  return (
    <div className="space-y-6">
      <section className="panel">
        <div className="grid gap-4 lg:grid-cols-[2fr,1fr,auto]">
          <div>
            <label className="label">股票关键字</label>
            <input
              className="input mt-2"
              value={keyword}
              onChange={(event) => setKeyword(event.target.value)}
              placeholder="输入代码、名称或行业"
            />
          </div>
          <div>
            <label className="label">行业筛选</label>
            <select className="input mt-2" value={industry} onChange={(event) => setIndustry(event.target.value)}>
              <option value="">全部行业</option>
              <option value="consumer">消费</option>
              <option value="new_energy">新能源</option>
              <option value="healthcare">医药医疗</option>
              <option value="technology">科技半导体</option>
            </select>
          </div>
          <div className="flex items-end">
            <button
              className="button-primary w-full"
              onClick={() => searchMutation.mutate({ keyword, industry: industry || undefined, limit: 20 })}
              disabled={searchMutation.isPending}
            >
              {searchMutation.isPending ? "查询中..." : "查询股票"}
            </button>
          </div>
        </div>
      </section>

      <section className="grid gap-6 xl:grid-cols-[1.15fr,1fr]">
        <div className="panel">
          <div className="flex items-center justify-between">
            <h2 className="text-lg font-semibold text-slate-900">查询结果</h2>
            <span className="text-sm text-slate-500">共 {searchMutation.data?.total ?? 0} 条</span>
          </div>
          <div className="mt-4 space-y-3">
            {(searchMutation.data?.results ?? []).length === 0 ? (
              <div className="rounded-xl bg-slate-50 px-4 py-3 text-sm text-slate-500">输入代码或名称后开始查询。</div>
            ) : (
              (searchMutation.data?.results ?? []).map((item: StockQueryItem) => (
                <button
                  key={item.symbol}
                  type="button"
                  className={`w-full rounded-2xl border p-4 text-left transition ${
                    selectedSymbol === item.symbol
                      ? "border-blue-500 bg-blue-50"
                      : "border-slate-200 bg-white hover:bg-slate-50"
                  }`}
                  onClick={() => {
                    setSelectedSymbol(item.symbol);
                    detailMutation.mutate(item.symbol);
                  }}
                >
                  <div className="flex items-center justify-between gap-4">
                    <div>
                      <div className="font-medium text-slate-900">
                        {item.name} {item.symbol}
                      </div>
                      <div className="mt-1 text-sm text-slate-500">
                        {item.industry} / {item.match_reason}
                      </div>
                    </div>
                    <div className="text-right text-sm text-slate-600">
                      <div>价格 {item.quote.price}</div>
                      <div className={item.quote.change_pct >= 0 ? "text-rose-600" : "text-emerald-700"}>
                        {item.quote.change_pct >= 0 ? "+" : ""}
                        {item.quote.change_pct}%
                      </div>
                    </div>
                  </div>
                </button>
              ))
            )}
          </div>
        </div>

        <div className="space-y-6">
          <div className="panel">
            <h2 className="text-lg font-semibold text-slate-900">股票详情</h2>
            {detailMutation.data ? (
              <div className="mt-4 space-y-4">
                <div>
                  <div className="text-xl font-semibold text-slate-900">
                    {detailMutation.data.name} {detailMutation.data.symbol}
                  </div>
                  <div className="mt-1 text-sm text-slate-500">{detailMutation.data.industry}</div>
                </div>
                <div className="grid gap-3 md:grid-cols-2">
                  {[
                    ["最新价格", detailMutation.data.quote.price],
                    ["涨跌幅", `${detailMutation.data.quote.change_pct}%`],
                    ["PE", detailMutation.data.quote.pe ?? "-"],
                    ["ROE", detailMutation.data.quote.roe ?? "-"],
                    ["营收增速", detailMutation.data.quote.revenue_growth ?? "-"],
                    ["总市值", detailMutation.data.quote.market_cap],
                  ].map(([label, value]) => (
                    <div key={String(label)} className="rounded-xl bg-slate-50 px-4 py-3">
                      <div className="label">{label}</div>
                      <div className="mt-2 text-base font-medium text-slate-900">{value}</div>
                    </div>
                  ))}
                </div>
                <TrendChart title={detailMutation.data.name} values={detailMutation.data.quote.price_series} />
              </div>
            ) : (
              <div className="mt-4 text-sm text-slate-500">请选择一只股票查看详情。</div>
            )}
          </div>

          <div className="panel">
            <h2 className="text-lg font-semibold text-slate-900">近期信息</h2>
            <div className="mt-4 space-y-3">
              {(detailMutation.data?.recent_news ?? []).length === 0 ? (
                <div className="rounded-xl bg-slate-50 px-4 py-3 text-sm text-slate-500">当前没有拿到更多相关新闻，详情页将以行情和基础信息为主。</div>
              ) : (
                (detailMutation.data?.recent_news ?? []).map((item: StockDetail["recent_news"][number]) => (
                  <div key={`${item.title}-${item.timestamp}`} className="rounded-2xl border border-slate-200 p-4">
                    <div className="flex items-center justify-between gap-4">
                      <div className="font-medium text-slate-900">{item.title}</div>
                      <div className="text-xs text-slate-500">{item.source_type}</div>
                    </div>
                    <p className="mt-2 text-sm leading-6 text-slate-700">{item.summary}</p>
                    <div className="mt-2 text-xs text-slate-500">{item.timestamp}</div>
                  </div>
                ))
              )}
            </div>
          </div>

          {selectedItem ? (
            <div className="panel">
              <h2 className="text-lg font-semibold text-slate-900">快速观察</h2>
              <ul className="mt-4 space-y-2 text-sm text-slate-700">
                <li className="rounded-xl bg-slate-50 px-4 py-3">代码或名称匹配后可直接查看结构化行情数据。</li>
                <li className="rounded-xl bg-slate-50 px-4 py-3">这里不走大模型，完全依赖结构化行情与新闻数据。</li>
                <li className="rounded-xl bg-slate-50 px-4 py-3">若新闻缺失，页面会明确展示而不是伪装成完整结果。</li>
              </ul>
            </div>
          ) : null}
        </div>
      </section>
    </div>
  );
}
