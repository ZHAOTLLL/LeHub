import { FormEvent, useState } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { addHolding, fetchPortfolio } from "../lib/api";

export function Portfolio() {
  const queryClient = useQueryClient();
  const portfolioQuery = useQuery({ queryKey: ["portfolio"], queryFn: fetchPortfolio });
  const [formState, setFormState] = useState({
    symbol: "",
    name: "",
    cost_price: 0,
    quantity: 0,
    weight_pct: 0,
    note: "",
  });

  const addHoldingMutation = useMutation({
    mutationFn: addHolding,
    onSuccess: () => {
      setFormState({
        symbol: "",
        name: "",
        cost_price: 0,
        quantity: 0,
        weight_pct: 0,
        note: "",
      });
      queryClient.invalidateQueries({ queryKey: ["portfolio"] });
    },
  });

  function onSubmit(event: FormEvent) {
    event.preventDefault();
    if (!formState.symbol.trim() || !formState.name.trim() || formState.cost_price <= 0 || formState.quantity <= 0) {
      return;
    }
    addHoldingMutation.mutate(formState);
  }

  const portfolio = portfolioQuery.data;

  return (
    <div className="grid gap-6 xl:grid-cols-[1.2fr,1fr]">
      <section className="space-y-6">
        {portfolioQuery.isError ? (
          <div className="panel border border-rose-200 bg-rose-50 text-sm text-rose-700">
            {(portfolioQuery.error as Error).message || "组合数据加载失败，请检查后端服务。"}
          </div>
        ) : null}
        <div className="panel">
          <h2 className="text-lg font-semibold text-slate-900">当前持仓</h2>
          <div className="mt-4 space-y-3">
            {(portfolio?.holdings ?? []).length === 0 ? (
              <div className="rounded-xl bg-slate-50 px-4 py-3 text-sm text-slate-500">
                当前还没有录入持仓。新增后，系统会结合最新行情给出规则化规划建议。
              </div>
            ) : null}
            {(portfolio?.holdings ?? []).map(
              (holding: {
                id: number;
                name: string;
                symbol: string;
                cost_price: number;
                quantity: number;
                weight_pct: number;
                note?: string;
              }) => (
                <div key={holding.id} className="rounded-2xl border border-slate-200 p-4">
                  <div className="flex items-center justify-between">
                    <div>
                      <h3 className="font-medium text-slate-900">
                        {holding.name} {holding.symbol}
                      </h3>
                      <p className="mt-1 text-sm text-slate-500">{holding.note || "无备注"}</p>
                    </div>
                    <div className="text-right text-sm text-slate-600">
                      <div>成本 {holding.cost_price}</div>
                      <div>仓位 {holding.weight_pct}%</div>
                    </div>
                  </div>
                </div>
              ),
            )}
          </div>
        </div>

        <div className="panel">
          <h2 className="text-lg font-semibold text-slate-900">观察列表</h2>
          <div className="mt-4 flex flex-wrap gap-2">
            {(portfolio?.watchlist ?? []).length ? (
              (portfolio?.watchlist ?? []).map(
                (item: {
                  symbol: string;
                  name: string;
                  industry?: string;
                  price?: number;
                  change_pct?: number;
                  market_source?: string;
                }) => (
                  <div key={item.symbol} className="rounded-2xl border border-slate-200 px-4 py-3 text-sm text-slate-700">
                    <div className="font-medium text-slate-900">
                      {item.name} {item.symbol}
                    </div>
                    <div className="mt-1 text-slate-500">
                      {item.industry ?? "未知行业"}
                      {typeof item.price === "number" ? ` / ${item.price.toFixed(2)}` : ""}
                      {typeof item.change_pct === "number" ? ` / ${item.change_pct >= 0 ? "+" : ""}${item.change_pct.toFixed(2)}%` : ""}
                    </div>
                    <div className="mt-1 text-xs text-slate-500">来源：{item.market_source ?? "unknown"}</div>
                  </div>
                ),
              )
            ) : (
              <div className="text-sm text-slate-500">当前没有观察列表标的。</div>
            )}
          </div>
        </div>

        <div className="panel">
          <h2 className="text-lg font-semibold text-slate-900">短期交易规划预览</h2>
          {portfolio?.runtime ? (
            <div className="mt-4 grid gap-3 md:grid-cols-5">
              {[
                ["行情", portfolio.runtime.market_source ?? "unknown"],
                ["新闻", portfolio.runtime.news_source ?? "not_used"],
                ["知识", portfolio.runtime.knowledge_source ?? "not_used"],
                ["模型", portfolio.runtime.llm_provider ?? "not_used"],
                ["状态", portfolio.runtime.llm_status ?? "not_used"],
              ].map(([label, value]) => (
                <div key={String(label)} className="rounded-xl bg-slate-50 px-3 py-3 text-sm text-slate-700">
                  <div className="text-xs text-slate-500">{label}</div>
                  <div className="mt-1 font-medium text-slate-900">{value}</div>
                </div>
              ))}
            </div>
          ) : null}
          {portfolio?.runtime?.degraded ? (
            <div className="mt-4 rounded-xl border border-amber-200 bg-amber-50 px-4 py-3 text-sm text-amber-800">
              当前规划包含降级链路，执行前请先核验最新价格。
            </div>
          ) : null}
          {portfolio?.runtime?.warnings?.length ? (
            <div className="mt-4 rounded-xl border border-amber-200 bg-amber-50 px-4 py-3 text-sm text-amber-800">
              {portfolio.runtime.warnings.map((warning: string) => (
                <div key={warning}>{warning}</div>
              ))}
            </div>
          ) : null}
          <div className="mt-4 grid gap-4 md:grid-cols-2">
            {portfolio?.planner_preview
              ? [
                  ["持仓概况", portfolio.planner_preview.holdings_overview],
                  ["当前判断", portfolio.planner_preview.current_view],
                  ["短期计划", portfolio.planner_preview.short_term_plan],
                  ["关键价位", portfolio.planner_preview.key_levels],
                  ["仓位建议", portfolio.planner_preview.position_advice],
                  ["风险提示", portfolio.planner_preview.risks],
                ].map(([title, items]) => (
                  <div key={String(title)} className="rounded-2xl border border-slate-200 p-4">
                    <h3 className="text-sm font-semibold text-slate-900">{title}</h3>
                    <ul className="mt-3 space-y-2 text-sm text-slate-700">
                      {(items as string[]).map((item) => (
                        <li key={item} className="rounded-xl bg-slate-50 px-3 py-2">
                          {item}
                        </li>
                      ))}
                    </ul>
                  </div>
                ))
              : null}
          </div>
        </div>
      </section>

      <section className="panel">
        <h2 className="text-lg font-semibold text-slate-900">新增持仓</h2>
        <form className="mt-4 space-y-4" onSubmit={onSubmit}>
          {addHoldingMutation.isError ? (
            <div className="rounded-xl border border-rose-200 bg-rose-50 px-4 py-3 text-sm text-rose-700">
              {(addHoldingMutation.error as Error).message || "持仓保存失败，请检查输入和后端服务。"}
            </div>
          ) : null}
          {[
            ["股票代码", "symbol"],
            ["名称", "name"],
            ["成本价", "cost_price"],
            ["数量", "quantity"],
            ["仓位占比", "weight_pct"],
            ["备注", "note"],
          ].map(([label, key]) => (
            <div key={key}>
              <label className="label">{label}</label>
              <input
                className="input mt-2"
                placeholder={key === "note" ? "可选备注" : undefined}
                value={String(formState[key as keyof typeof formState])}
                onChange={(event) =>
                  setFormState((prev) => ({
                    ...prev,
                    [key]:
                      key === "cost_price" || key === "quantity" || key === "weight_pct"
                        ? Number(event.target.value)
                        : event.target.value,
                  }))
                }
              />
            </div>
          ))}
          <button
            className="button-primary w-full"
            disabled={
              addHoldingMutation.isPending ||
              !formState.symbol.trim() ||
              !formState.name.trim() ||
              formState.cost_price <= 0 ||
              formState.quantity <= 0
            }
          >
            {addHoldingMutation.isPending ? "保存中..." : "保存持仓"}
          </button>
        </form>
      </section>
      {portfolio?.disclaimer ? <div className="xl:col-span-2 text-xs leading-6 text-slate-500">{portfolio.disclaimer}</div> : null}
    </div>
  );
}
