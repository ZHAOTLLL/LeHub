import { useQuery } from "@tanstack/react-query";
import { fetchSystemStatus } from "../lib/api";

export function SystemStatus() {
  const { data } = useQuery({ queryKey: ["system-status"], queryFn: fetchSystemStatus });

  return (
    <div className="space-y-6">
      <section className="panel">
        <h2 className="text-lg font-semibold text-slate-900">运行状态</h2>
        <p className="mt-2 text-sm text-slate-600">这里展示当前模型、数据源和知识库运行状态，便于判断结果是否来自实时链路或降级路径。</p>
        {data?.runtime_mode ? (
          <div className="mt-4 rounded-xl bg-slate-50 px-4 py-3 text-sm text-slate-700">系统模式：{data.runtime_mode}</div>
        ) : null}
        <div className="mt-4 grid gap-4 md:grid-cols-2 xl:grid-cols-4">
          {[
            ["模型 Provider", data?.llm_provider ?? "..."],
            ["行情 Provider", data?.market_provider ?? "..."],
            ["新闻 Provider", data?.news_provider ?? "..."],
            ["向量存储", data?.vector_store_provider ?? "..."],
          ].map(([label, value]) => (
            <div key={label} className="rounded-2xl border border-slate-200 p-4">
              <div className="label">{label}</div>
              <div className="mt-3 text-base font-semibold text-slate-900">{value}</div>
            </div>
          ))}
        </div>
        {(data?.warnings ?? []).length ? (
          <div className="mt-4 space-y-2">
            {data.warnings.map((warning: string) => (
              <div key={warning} className="rounded-xl border border-amber-200 bg-amber-50 px-4 py-3 text-sm text-amber-800">
                {warning}
              </div>
            ))}
          </div>
        ) : null}
      </section>

      <section className="panel">
        <h2 className="text-lg font-semibold text-slate-900">知识库与行业支持</h2>
        <div className="mt-4 space-y-3">
          {(data?.knowledge_base_status ?? []).map((item: { industry: string; status: string; mode: string; document_count?: number }) => (
            <div key={item.industry} className="flex items-center justify-between rounded-2xl border border-slate-200 p-4">
              <div>
                <div className="font-medium text-slate-900">{item.industry}</div>
                <div className="mt-1 text-sm text-slate-500">
                  {item.mode}
                  {typeof item.document_count === "number" ? ` / 文档 ${item.document_count}` : ""}
                </div>
              </div>
              <div className="rounded-full bg-emerald-50 px-3 py-1 text-sm text-emerald-700">{item.status}</div>
            </div>
          ))}
        </div>
      </section>

      <section className="panel">
        <h2 className="text-lg font-semibold text-slate-900">框架职责说明</h2>
        <div className="mt-4 grid gap-4 lg:grid-cols-2">
          <div className="rounded-2xl border border-slate-200 p-4">
            <div className="font-medium text-slate-900">LangGraph</div>
            <div className="mt-2 text-sm leading-6 text-slate-600">
              负责研究编排和 Agent 路由，是调用过程可视化里“先走哪一步”的来源。
            </div>
          </div>
          <div className="rounded-2xl border border-slate-200 p-4">
            <div className="font-medium text-slate-900">LangChain</div>
            <div className="mt-2 text-sm leading-6 text-slate-600">
              负责提示模板和模型调用边界，是执行轨迹里提示构造与大模型摘要生成的承载层。
            </div>
          </div>
        </div>
      </section>
    </div>
  );
}
