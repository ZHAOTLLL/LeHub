import { useState } from "react";
import { useMutation } from "@tanstack/react-query";
import { submitResearch } from "../lib/api";
import { ReportView } from "../components/report/ReportView";

export function Research() {
  const [query, setQuery] = useState("帮我分析一下宁德时代未来几天的交易计划");
  const [symbol, setSymbol] = useState("300750.SZ");
  const [industryHint, setIndustryHint] = useState("new_energy");
  const [includeTradePlan, setIncludeTradePlan] = useState(true);
  const [riskProfile, setRiskProfile] = useState<"conservative" | "balanced" | "aggressive" | "ultra_short">(
    "balanced",
  );

  const researchMutation = useMutation({
    mutationFn: submitResearch,
  });

  return (
    <div className="space-y-6">
      <section className="panel">
        <div className="grid gap-4 lg:grid-cols-[2fr,1fr,1fr,1fr]">
          <div>
            <label className="label">研究问题</label>
            <textarea className="input mt-2 min-h-32" value={query} onChange={(event) => setQuery(event.target.value)} />
          </div>
          <div>
            <label className="label">股票代码</label>
            <input className="input mt-2" value={symbol} onChange={(event) => setSymbol(event.target.value)} />
          </div>
          <div>
            <label className="label">行业提示</label>
            <input className="input mt-2" value={industryHint} onChange={(event) => setIndustryHint(event.target.value)} />
          </div>
          <div>
            <label className="label">风险偏好</label>
            <select className="input mt-2" value={riskProfile} onChange={(event) => setRiskProfile(event.target.value as typeof riskProfile)}>
              <option value="conservative">保守</option>
              <option value="balanced">稳健</option>
              <option value="aggressive">激进</option>
              <option value="ultra_short">超短</option>
            </select>
          </div>
          <div className="lg:col-span-2">
            <label className="mt-1 flex items-center gap-3 text-sm text-slate-700">
              <input
                type="checkbox"
                checked={includeTradePlan}
                onChange={(event) => setIncludeTradePlan(event.target.checked)}
              />
              同时生成交易规划辅助
            </label>
            <p className="mt-2 text-xs leading-6 text-slate-500">
              研究页会展示来源、告警和降级状态；如果 Ark 或实时新闻不可用，结果会明确标注。
            </p>
          </div>
          <div className="flex items-end">
            <button
              className="button-primary w-full"
              onClick={() =>
                researchMutation.mutate({
                  query,
                  symbol,
                  industry_hint: industryHint || undefined,
                  risk_profile: riskProfile,
                  include_trade_plan: includeTradePlan,
                })
              }
              disabled={researchMutation.isPending}
            >
              {researchMutation.isPending ? "生成中..." : "开始研究"}
            </button>
          </div>
        </div>
      </section>

      {researchMutation.isError ? (
        <section className="panel border border-rose-200 bg-rose-50 text-sm text-rose-700">
          {(researchMutation.error as Error).message || "研究请求失败，请检查后端服务、Ark 配置和网络连接。"}
        </section>
      ) : null}

      {researchMutation.isPending ? (
        <section className="panel">
          <h2 className="text-lg font-semibold text-slate-900">执行中</h2>
          <div className="mt-3 space-y-2 text-sm text-slate-600">
            <div>1. LangGraph Supervisor 正在判断任务路由</div>
            <div>2. Search Agent 正在查询行情与新闻</div>
            <div>3. RAG 正在检索行业和标的知识</div>
            <div>4. LangChain 正在构造提示并调用大模型</div>
            <div>5. 研究完成后会尝试增量写回 RAG 运行时知识</div>
          </div>
        </section>
      ) : null}

      {researchMutation.data ? (
        <ReportView {...researchMutation.data} />
      ) : (
        <section className="panel text-sm text-slate-600">
          提交研究请求后，这里会展示围绕问题生成的结构化报告、数据来源、降级警告和可选交易规划辅助输出。
        </section>
      )}
    </div>
  );
}
