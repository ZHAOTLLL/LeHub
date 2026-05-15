import { useState } from "react";
import { useMutation } from "@tanstack/react-query";
import { submitScreener } from "../lib/api";
import { TrendChart } from "../components/charts/TrendChart";

export function Screener() {
  const [query, setQuery] = useState("帮我筛选一下未来一年业绩高增长、估值不要太贵的半导体股票，优先看前5只");
  const screenerMutation = useMutation({
    mutationFn: submitScreener,
  });

  return (
    <div className="space-y-6">
      <section className="panel">
        <div className="grid gap-4">
          <div>
            <label className="label">自然语言筛选需求</label>
            <textarea className="input mt-2 min-h-28" value={query} onChange={(event) => setQuery(event.target.value)} />
            <div className="mt-2 text-xs text-slate-500">
              直接描述你的偏好，例如“筛选低估值高股息的消费龙头”或“找 3 只高成长但不是纯题材炒作的新能源股”。
            </div>
          </div>
          <div className="flex justify-end">
            <button
              className="button-primary min-w-40"
              onClick={() =>
                screenerMutation.mutate({
                  query,
                })
              }
              disabled={screenerMutation.isPending}
            >
              {screenerMutation.isPending ? "筛选中..." : "开始筛选"}
            </button>
          </div>
        </div>
      </section>

      {screenerMutation.isError ? (
        <section className="panel border border-rose-200 bg-rose-50 text-sm text-rose-700">
          {(screenerMutation.error as Error).message || "筛选失败，请检查后端服务和数据源配置。"}
        </section>
      ) : null}

      {screenerMutation.isPending ? (
        <section className="panel text-sm text-slate-600">正在解析自然语言条件、压缩候选股票池并生成筛选摘要。</section>
      ) : null}

      {screenerMutation.data?.runtime ? (
        <section className="panel">
          {screenerMutation.data.runtime.degraded ? (
            <div className="mb-4 rounded-xl border border-amber-200 bg-amber-50 px-4 py-3 text-sm text-amber-800">
              当前筛选结果包含降级链路，请重点核验行情来源和财务字段完整性。
            </div>
          ) : null}
          <div className="grid gap-3 md:grid-cols-5">
            {[
              ["行情", screenerMutation.data.runtime.market_source ?? "unknown"],
              ["新闻", screenerMutation.data.runtime.news_source ?? "not_used"],
              ["知识", screenerMutation.data.runtime.knowledge_source ?? "not_used"],
              ["模型", screenerMutation.data.runtime.llm_provider ?? "not_used"],
              ["状态", screenerMutation.data.runtime.llm_status ?? "not_used"],
            ].map(([label, value]) => (
              <div key={String(label)} className="rounded-xl bg-slate-50 px-3 py-3 text-sm text-slate-700">
                <div className="text-xs text-slate-500">{label}</div>
                <div className="mt-1 font-medium text-slate-900">{value}</div>
              </div>
            ))}
          </div>
          {screenerMutation.data.runtime.warnings?.length ? (
            <div className="mt-4 rounded-xl border border-amber-200 bg-amber-50 px-4 py-3 text-sm text-amber-800">
              {screenerMutation.data.runtime.warnings.map((warning: string) => (
                <div key={warning}>{warning}</div>
              ))}
            </div>
          ) : null}
        </section>
      ) : null}

      {screenerMutation.data?.summary ? (
        <section className="panel">
          <h2 className="text-lg font-semibold text-slate-900">筛选回答</h2>
          <p className="mt-3 text-sm leading-7 text-slate-700">{screenerMutation.data.summary}</p>
          {screenerMutation.data.optimized_query ? (
            <div className="mt-4 rounded-xl bg-slate-50 px-4 py-3 text-sm text-slate-600">
              <span className="text-slate-500">压缩后的筛选意图：</span>
              {screenerMutation.data.optimized_query}
            </div>
          ) : null}
        </section>
      ) : null}

      {screenerMutation.data?.execution_trace?.length ? (
        <section className="panel">
          <h2 className="text-lg font-semibold text-slate-900">筛选执行过程</h2>
          <div className="mt-4 space-y-3">
            {screenerMutation.data.execution_trace.map(
              (step: { step_id: string; label: string; layer: string; status: string; duration_ms: number; detail?: Record<string, string | number | boolean | null> }, index: number) => (
                <div key={`${step.step_id}-${index}`} className="rounded-2xl border border-slate-200 p-4">
                  <div className="flex flex-wrap items-center gap-2 text-xs">
                    <span className="rounded-full bg-slate-100 px-3 py-1 text-slate-700">{step.layer}</span>
                    <span className="rounded-full bg-blue-50 px-3 py-1 text-blue-700">{step.status}</span>
                    <span className="text-slate-500">{step.duration_ms} ms</span>
                  </div>
                  <div className="mt-2 text-sm font-semibold text-slate-900">{step.label}</div>
                  {step.detail ? (
                    <div className="mt-3 grid gap-2 md:grid-cols-2">
                      {Object.entries(step.detail).map(([key, value]) => (
                        <div key={key} className="rounded-xl bg-slate-50 px-3 py-2 text-sm text-slate-700">
                          <span className="text-slate-500">{key}：</span>
                          <span>{String(value)}</span>
                        </div>
                      ))}
                    </div>
                  ) : null}
                </div>
              ),
            )}
          </div>
        </section>
      ) : null}

      <section className="grid gap-6 xl:grid-cols-[1.3fr,1fr]">
        <div className="panel">
          <h2 className="text-lg font-semibold text-slate-900">筛选结果</h2>
          <div className="mt-4 space-y-3">
            {(screenerMutation.data?.results ?? []).length === 0 && !screenerMutation.isPending ? (
              <div className="rounded-xl bg-slate-50 px-4 py-3 text-sm text-slate-500">
                当前没有命中结果。可以改写自然语言问题，或者放宽阈值后再试。
              </div>
            ) : null}
            {(screenerMutation.data?.results ?? []).map(
              (item: {
                symbol: string;
                name: string;
                industry: string;
                score: number;
                rationale: string[];
                quote: { pe?: number; roe?: number; revenue_growth?: number };
              }) => (
                <div key={item.symbol} className="rounded-2xl border border-slate-200 p-4">
                  <div className="flex items-center justify-between">
                    <div>
                      <h3 className="font-medium text-slate-900">
                        {item.name} {item.symbol}
                      </h3>
                      <p className="mt-1 text-sm text-slate-500">{item.industry}</p>
                    </div>
                    <div className="rounded-full bg-blue-50 px-3 py-1 text-sm font-medium text-blue-700">评分 {item.score}</div>
                  </div>
                  <div className="mt-3 grid gap-2 md:grid-cols-3 text-sm text-slate-600">
                    <div>PE: {item.quote.pe ?? "暂无"}</div>
                    <div>ROE: {item.quote.roe ?? "暂无"}</div>
                    <div>营收增速: {item.quote.revenue_growth ?? "暂无"}</div>
                  </div>
                  <ul className="mt-3 space-y-2 text-sm text-slate-700">
                    {item.rationale.map((text) => (
                      <li key={text} className="rounded-xl bg-slate-50 px-3 py-2">
                        {text}
                      </li>
                    ))}
                  </ul>
                </div>
              ),
            )}
          </div>
        </div>

        <div className="panel">
          <h2 className="text-lg font-semibold text-slate-900">趋势示意</h2>
          {screenerMutation.data?.results?.[0] ? (
            <TrendChart
              title={screenerMutation.data.results[0].name}
              values={screenerMutation.data.results[0].quote.price_series}
            />
          ) : (
            <div className="mt-4 text-sm text-slate-500">完成筛选后，这里展示评分最高股票最近一段价格序列。</div>
          )}
        </div>
      </section>

      {screenerMutation.data?.disclaimer ? <div className="text-xs leading-6 text-slate-500">{screenerMutation.data.disclaimer}</div> : null}
    </div>
  );
}
