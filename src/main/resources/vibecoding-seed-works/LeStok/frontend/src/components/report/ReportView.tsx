type Section = {
  title: string;
  items: string[];
};

type Source = {
  title: string;
  source_type: string;
  summary: string;
  timestamp: string;
  url?: string | null;
};

type Planner = {
  holdings_overview: string[];
  current_view: string[];
  short_term_plan: string[];
  key_levels: string[];
  position_advice: string[];
  risks: string[];
};

type Runtime = {
  market_source?: string | null;
  news_source?: string | null;
  knowledge_source?: string | null;
  llm_provider?: string | null;
  llm_status?: string | null;
  knowledge_update_status?: string | null;
  knowledge_documents_added?: number | null;
  degraded?: boolean;
  warnings?: string[];
};

type TraceStep = {
  step_id: string;
  label: string;
  layer: string;
  status: "completed" | "fallback" | "skipped" | "error" | "running";
  started_at: string;
  ended_at: string;
  duration_ms: number;
  detail?: Record<string, string | number | boolean | null>;
};

type ReportViewProps = {
  summary: string;
  facts: Section;
  analysis: Section;
  conclusion: Section;
  risks: Section;
  quote?: {
    symbol: string;
    name: string;
    price: number;
    change_pct: number;
    market_cap: number;
    pe?: number | null;
    roe?: number | null;
    revenue_growth?: number | null;
    price_series: number[];
  } | null;
  sources: Source[];
  routing: string[];
  planner?: Planner | null;
  runtime?: Runtime;
  execution_trace?: TraceStep[];
  disclaimer?: string;
};

function statusStyle(status: TraceStep["status"]) {
  if (status === "completed") return "bg-emerald-50 text-emerald-700";
  if (status === "fallback") return "bg-amber-50 text-amber-700";
  if (status === "skipped") return "bg-slate-100 text-slate-600";
  if (status === "error") return "bg-rose-50 text-rose-700";
  return "bg-blue-50 text-blue-700";
}

function SectionCard({ section }: { section: Section }) {
  return (
    <div className="panel">
      <h3 className="text-base font-semibold text-slate-900">{section.title}</h3>
      <ul className="mt-3 space-y-2 text-sm text-slate-700">
        {section.items.map((item) => (
          <li key={item} className="rounded-xl bg-slate-50 px-3 py-2">
            {item}
          </li>
        ))}
      </ul>
    </div>
  );
}

export function ReportView({
  summary,
  facts,
  analysis,
  conclusion,
  risks,
  sources,
  quote,
  routing,
  planner,
  runtime,
  execution_trace,
  disclaimer,
}: ReportViewProps) {
  return (
    <div className="space-y-6">
      <div className="panel">
        <div className="label">研究摘要</div>
        <p className="mt-3 text-sm leading-7 text-slate-700">{summary}</p>
        {runtime?.degraded ? (
          <div className="mt-4 rounded-xl border border-amber-200 bg-amber-50 px-4 py-3 text-sm text-amber-800">
            当前结果包含降级路径，请结合下方来源和警告判断可用性。
          </div>
        ) : null}
        <div className="mt-4 grid gap-3 md:grid-cols-2 xl:grid-cols-7">
          {[
            ["行情", runtime?.market_source ?? "unknown"],
            ["新闻", runtime?.news_source ?? "unknown"],
            ["知识", runtime?.knowledge_source ?? "unknown"],
            ["模型", runtime?.llm_provider ?? "unknown"],
            ["生成状态", runtime?.llm_status ?? "unknown"],
            ["知识更新", runtime?.knowledge_update_status ?? "unknown"],
            ["新增片段", String(runtime?.knowledge_documents_added ?? 0)],
          ].map(([label, value]) => (
            <div key={String(label)} className="rounded-xl bg-slate-50 px-3 py-3 text-sm text-slate-700">
              <div className="text-xs text-slate-500">{label}</div>
              <div className="mt-1 font-medium text-slate-900">{value}</div>
            </div>
          ))}
        </div>
        {runtime?.warnings?.length ? (
          <div className="mt-4 rounded-xl border border-amber-200 bg-amber-50 px-4 py-3 text-sm text-amber-800">
            {runtime.warnings.map((warning) => (
              <div key={warning}>{warning}</div>
            ))}
          </div>
        ) : null}
        <div className="mt-4 flex flex-wrap gap-2">
          {routing.map((route) => (
            <span key={route} className="rounded-full bg-blue-50 px-3 py-1 text-xs text-blue-700">
              {route}
            </span>
          ))}
        </div>
      </div>

      {quote ? (
        <div className="panel">
          <h3 className="text-base font-semibold text-slate-900">标的快照</h3>
          <div className="mt-4 grid gap-3 md:grid-cols-2 xl:grid-cols-6">
            {[
              ["标的", `${quote.name} ${quote.symbol}`],
              ["最新价", quote.price.toFixed(2)],
              ["涨跌幅", `${quote.change_pct >= 0 ? "+" : ""}${quote.change_pct.toFixed(2)}%`],
              ["总市值", `${quote.market_cap.toFixed(2)} 亿`],
              ["PE", quote.pe ?? "暂无"],
              ["ROE", quote.roe ?? "暂无"],
            ].map(([label, value]) => (
              <div key={String(label)} className="rounded-xl bg-slate-50 px-3 py-3 text-sm text-slate-700">
                <div className="text-xs text-slate-500">{label}</div>
                <div className="mt-1 font-medium text-slate-900">{value}</div>
              </div>
            ))}
          </div>
        </div>
      ) : null}

      <div className="grid gap-4 lg:grid-cols-2">
        <SectionCard section={facts} />
        <SectionCard section={analysis} />
        <SectionCard section={conclusion} />
        <SectionCard section={risks} />
      </div>

      {execution_trace?.length ? (
        <div className="panel">
          <h3 className="text-base font-semibold text-slate-900">调用过程可视化</h3>
          <div className="mt-2 text-sm text-slate-600">
            按实际执行顺序展示 LangGraph 路由、RAG 检索、LangChain 提示构造、大模型调用和知识写回过程。
          </div>
          <div className="mt-4 space-y-3">
            {execution_trace.map((step, index) => (
              <div key={`${step.step_id}-${index}`} className="rounded-2xl border border-slate-200 p-4">
                <div className="flex flex-wrap items-center gap-2">
                  <span className="rounded-full bg-slate-100 px-3 py-1 text-xs text-slate-700">{step.layer}</span>
                  <span className={`rounded-full px-3 py-1 text-xs ${statusStyle(step.status)}`}>{step.status}</span>
                  <span className="text-xs text-slate-500">{step.duration_ms} ms</span>
                </div>
                <div className="mt-3 text-sm font-semibold text-slate-900">
                  {index + 1}. {step.label}
                </div>
                {step.detail && Object.keys(step.detail).length ? (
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
            ))}
          </div>
        </div>
      ) : null}

      {planner ? (
        <div className="panel">
          <h3 className="text-base font-semibold text-slate-900">交易规划辅助</h3>
          <div className="mt-4 grid gap-4 lg:grid-cols-2">
            {[
              ["持仓概况", planner.holdings_overview],
              ["当前判断", planner.current_view],
              ["明日/短期操作计划", planner.short_term_plan],
              ["关键价位", planner.key_levels],
              ["仓位建议", planner.position_advice],
              ["风险提示", planner.risks],
            ].map(([title, items]) => (
              <div key={String(title)} className="rounded-2xl border border-slate-200 p-4">
                <h4 className="text-sm font-semibold text-slate-900">{title}</h4>
                <ul className="mt-3 space-y-2 text-sm text-slate-700">
                  {(items as string[]).map((item) => (
                    <li key={item} className="rounded-xl bg-slate-50 px-3 py-2">
                      {item}
                    </li>
                  ))}
                </ul>
              </div>
            ))}
          </div>
        </div>
      ) : null}

      <div className="panel">
        <h3 className="text-base font-semibold text-slate-900">证据来源</h3>
        <div className="mt-4 space-y-3">
          {sources.length === 0 ? (
            <div className="rounded-xl bg-slate-50 px-4 py-3 text-sm text-slate-500">当前结果未引用外部新闻，主要基于知识库和结构化行情数据生成。</div>
          ) : (
            sources.map((source) => (
              <div key={`${source.title}-${source.timestamp}`} className="rounded-2xl border border-slate-200 p-4">
                <div className="flex items-center justify-between gap-4">
                  <h4 className="text-sm font-semibold text-slate-900">{source.title}</h4>
                  <span className="text-xs text-slate-500">{source.source_type}</span>
                </div>
                <p className="mt-2 text-sm leading-6 text-slate-700">{source.summary}</p>
                <div className="mt-2 text-xs text-slate-500">{source.timestamp}</div>
                {source.url ? (
                  <a className="mt-2 inline-block text-xs text-blue-600 hover:text-blue-700" href={source.url} target="_blank" rel="noreferrer">
                    查看原文
                  </a>
                ) : null}
              </div>
            ))
          )}
        </div>
      </div>
      {disclaimer ? <div className="text-xs leading-6 text-slate-500">{disclaimer}</div> : null}
    </div>
  );
}
