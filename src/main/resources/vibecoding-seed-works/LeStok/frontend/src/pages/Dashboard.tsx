import { useQuery } from "@tanstack/react-query";
import { fetchPortfolio, fetchSystemStatus } from "../lib/api";
import { MetricCard } from "../components/ui/MetricCard";

export function Dashboard() {
  const systemQuery = useQuery({ queryKey: ["system-status"], queryFn: fetchSystemStatus });
  const portfolioQuery = useQuery({ queryKey: ["portfolio"], queryFn: fetchPortfolio });

  const system = systemQuery.data;
  const portfolio = portfolioQuery.data;

  return (
    <div className="space-y-6">
      <section className="panel">
        <div className="label">系统简介</div>
        <h2 className="mt-3 text-2xl font-semibold text-slate-900">多 Agent 股票研究与短期交易规划系统</h2>
        <p className="mt-3 max-w-3xl text-sm leading-7 text-slate-600">
          该系统将 Supervisor、行业分析、股票筛选、搜索补全和交易规划模块串成一条完整链路，并通过统一报告结构输出研究结论、来源与风险提示。
        </p>
      </section>

      <section className="grid gap-4 md:grid-cols-2 xl:grid-cols-4">
        <MetricCard
          label="知识行业数"
          value={system ? String(system.supported_industries.length) : "..."}
          hint="消费 / 新能源 / 医药 / 科技"
        />
        <MetricCard
          label="持仓数量"
          value={portfolio ? String(portfolio.holdings.length) : "..."}
          hint="支持本地录入和实时规划预览"
        />
        <MetricCard
          label="模型提供方"
          value={system?.llm_provider ?? "..."}
          hint={system?.runtime_mode === "degraded" ? "当前存在降级链路" : "优先连接真实研究链路"}
        />
        <MetricCard
          label="数据状态"
          value={system?.market_provider ?? "..."}
          hint="实时行情优先，失败时使用本地快照"
        />
      </section>

      <section className="grid gap-4 lg:grid-cols-2">
        <div className="panel">
          <h3 className="text-base font-semibold text-slate-900">已接入能力</h3>
          <ul className="mt-3 space-y-2 text-sm text-slate-700">
            <li>研究问答与行业路由</li>
            <li>结构化事实、分析、结论与风险输出</li>
            <li>股票筛选与最近价格序列展示</li>
            <li>持仓管理与短期交易规划辅助</li>
          </ul>
        </div>
        <div className="panel">
          <h3 className="text-base font-semibold text-slate-900">当前系统状态</h3>
          <div className="mt-3 space-y-2 text-sm text-slate-700">
            {(system?.warnings ?? []).map((warning: string) => (
              <div key={warning} className="rounded-xl border border-amber-200 bg-amber-50 px-3 py-2 text-amber-800">
                {warning}
              </div>
            ))}
            {(system?.knowledge_base_status ?? []).map((item: { industry: string; status: string; mode: string }) => (
              <div key={item.industry} className="flex items-center justify-between rounded-xl bg-slate-50 px-3 py-2">
                <span>{item.industry}</span>
                <span className="text-xs text-slate-500">
                  {item.status} / {item.mode}
                </span>
              </div>
            ))}
          </div>
        </div>
      </section>

      <section className="grid gap-4 lg:grid-cols-2">
        <div className="panel">
          <h3 className="text-base font-semibold text-slate-900">LangGraph 所在位置</h3>
          <p className="mt-3 text-sm leading-7 text-slate-700">
            LangGraph 位于研究编排层，负责把 `supervisor`、`search_agent`、`industry_agent` 组织成可追踪的研究工作流，并输出路由与执行顺序。
          </p>
        </div>
        <div className="panel">
          <h3 className="text-base font-semibold text-slate-900">LangChain 所在位置</h3>
          <p className="mt-3 text-sm leading-7 text-slate-700">
            LangChain 位于提示构造与模型交互边界，用于组织研究摘要提示模板，并把 RAG、行情与新闻上下文送入大模型生成阶段。
          </p>
        </div>
      </section>
    </div>
  );
}
