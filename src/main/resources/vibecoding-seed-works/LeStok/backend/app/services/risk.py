from __future__ import annotations

from app.schemas import PlannerSection, QuoteData


def _safe_pct(numerator: float, denominator: float) -> float | None:
    if denominator == 0:
        return None
    return round((numerator / denominator) * 100, 2)


def build_trade_plan(
    symbol: str | None,
    risk_profile: str,
    holdings_text: list[str],
    quote: QuoteData | None,
) -> PlannerSection:
    volatility_label = "波动中性"
    trend_label = "等待进一步确认"
    execution_bias = "更适合先观察再执行"
    if quote and abs(quote.change_pct) > 4:
        volatility_label = "短线波动较高"
    elif quote and abs(quote.change_pct) > 2:
        volatility_label = "短线波动偏高"

    if quote:
        if quote.change_pct >= 3:
            trend_label = "趋势偏强，但不宜追高"
        elif quote.change_pct <= -3:
            trend_label = "短线承压，优先控制回撤"
        else:
            trend_label = "趋势未破坏，可继续观察量价确认"
        if quote.change_pct >= 2:
            execution_bias = "若已有利润垫，更适合分批锁定收益而非追高"
        elif quote.change_pct <= -2:
            execution_bias = "若接近关键支撑，更适合等待止跌确认后再决定是否承接"
        else:
            execution_bias = "更适合围绕区间与量价确认分批执行"

    risk_map = {
        "conservative": "以控制回撤和等待确认信号为主",
        "balanced": "在控制仓位的前提下可做小幅调仓",
        "aggressive": "可围绕强势趋势做分批交易，但需严格止损",
        "ultra_short": "只适合轻仓快进快出，纪律比观点更重要",
    }

    key_levels = []
    position_context: list[str] = []
    if quote and quote.price_series:
        window = quote.price_series[-5:] if len(quote.price_series) >= 5 else quote.price_series
        support = min(window)
        pressure = max(window)
        mid = (support + pressure) / 2
        distance_to_support = _safe_pct(quote.price - support, support)
        distance_to_pressure = _safe_pct(pressure - quote.price, quote.price)
        short_momentum = round(quote.price - window[0], 2)
        key_levels = [
            f"近端支撑参考 {support:.2f}",
            f"近端压力参考 {pressure:.2f}",
            f"中枢参考 {mid:.2f}，若反复跌破且放量，应降低风险暴露。",
        ]
        if distance_to_support is not None and distance_to_pressure is not None:
            position_context.extend(
                [
                    f"当前价距近端支撑约 {distance_to_support:.2f}%，距近端压力约 {distance_to_pressure:.2f}%。",
                    f"最近观察窗口价格变动约 {short_momentum:+.2f} 元，可结合量能判断是趋势延续还是区间震荡。",
                ]
            )
    else:
        key_levels = ["当前缺少足够价格序列，建议补充最近 5 到 20 个交易日行情后再确认关键价位。"]
        position_context.append("缺少连续价格序列时，计划只能偏风控视角，执行前应先补行情。")

    holding_count = len(holdings_text)
    position_cap = {
        "conservative": "10%",
        "balanced": "15%",
        "aggressive": "20%",
        "ultra_short": "25%",
    }.get(risk_profile, "15%")

    plan_steps = [
        f"先围绕 {support:.2f}-{pressure:.2f} 区间观察量价确认后再决定加减仓。"
        if quote and quote.price_series
        else "先确认量价是否延续，再决定加减仓，不在信息缺口下追涨。",
        "若出现与原假设相反的公告、业绩或板块资金信号，应先缩小试错仓位。",
        f"{'若短线冲高，可优先兑现部分浮盈。' if quote and quote.change_pct > 2 else '若仍处震荡区间，优先等回踩或放量突破后的确认。'}",
        execution_bias,
    ]
    if symbol:
        plan_steps.append(f"继续跟踪 {symbol} 的公告、财报与板块联动，避免只凭单日走势做决策。")

    return PlannerSection(
        holdings_overview=holdings_text or ["当前未录入持仓，系统按观察仓位视角给出建议。"],
        current_view=[
            f"风险偏好识别为：{risk_profile}",
            f"当前标的短线环境判断：{volatility_label}",
            trend_label,
            risk_map.get(risk_profile, risk_map["balanced"]),
            *position_context[:2],
        ],
        short_term_plan=plan_steps,
        key_levels=key_levels,
        position_advice=[
            f"当前持仓数 {holding_count}，单票新增仓位建议控制在总仓位的 {position_cap} 以内。",
            "未确认趋势延续前，新增仓位宜分两到三次完成，避免一次性打满。",
            "总仓位管理应优先服从回撤承受能力，而不是预设收益目标。",
            "若盘中价格快速接近压力位但量能未继续放大，更适合先减小攻击性仓位。",
        ],
        risks=[
            "行业政策、财报、公告与流动性变化都可能导致短期判断失效。",
            "若关键价位基于缓存行情生成，盘中执行前仍需核验最新价格。",
            "任何交易计划都只是辅助框架，不应替代独立风控判断。",
        ],
    )
