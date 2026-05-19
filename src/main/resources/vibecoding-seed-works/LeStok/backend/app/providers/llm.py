from __future__ import annotations

from dataclasses import dataclass
import json
import re
from typing import Any, Protocol

from app.core.config import get_settings


class LLMProvider(Protocol):
    provider_name: str
    is_live: bool

    def generate_industry_summary(
        self,
        *,
        query: str,
        industry: str,
        symbol: str | None,
        knowledge: list[str],
        facts: list[str],
        sources: list[str],
    ) -> str: ...

    def generate_research_answer(
        self,
        *,
        query: str,
        industry: str,
        symbol: str | None,
        knowledge: list[str],
        facts: list[str],
        sources: list[str],
    ) -> dict[str, Any]: ...

    def generate_screener_answer(
        self,
        *,
        query: str,
        optimized_query: str,
        candidates: list[str],
    ) -> dict[str, Any]: ...


def _extract_json_payload(text: str) -> dict[str, Any] | None:
    cleaned = text.strip()
    if cleaned.startswith("```"):
        cleaned = re.sub(r"^```(?:json)?", "", cleaned).strip()
        cleaned = re.sub(r"```$", "", cleaned).strip()
    match = re.search(r"\{.*\}", cleaned, re.S)
    if not match:
        return None
    try:
        payload = json.loads(match.group(0))
    except json.JSONDecodeError:
        return None
    return payload if isinstance(payload, dict) else None


@dataclass
class DemoLLMProvider:
    provider_name: str = "demo"
    is_live: bool = False

    def generate_industry_summary(
        self,
        *,
        query: str,
        industry: str,
        symbol: str | None,
        knowledge: list[str],
        facts: list[str],
        sources: list[str],
    ) -> str:
        symbol_text = symbol or "未指定标的"
        return (
            f"当前问题围绕 {industry} 行业与 {symbol_text} 展开，建议先核验最新行情、公告与行业景气，"
            "再评估基本面与估值是否匹配。"
        )

    def generate_research_answer(
        self,
        *,
        query: str,
        industry: str,
        symbol: str | None,
        knowledge: list[str],
        facts: list[str],
        sources: list[str],
    ) -> dict[str, Any]:
        subject = symbol or industry
        return {
            "summary": f"围绕“{query}”，当前更值得先看 {subject} 的最新价格、基本面兑现和近期催化是否支持你的判断。",
            "analysis": [
                *(facts[:2] or ["当前高价值事实数据有限，需要继续补充。"]),
                *(knowledge[:2] or ["知识库可用信息较少，回答主要依赖结构化行情数据。"]),
            ][:4],
            "conclusion": [
                f"针对“{query}”，现阶段更适合先确认 {subject} 的核心变量，再决定是否形成明确观点。",
                "如果问题涉及目标价、涨跌空间或交易时点，当前证据更适合作为方向参考而非精确定价。",
            ],
            "risks": [
                "问题如果涉及未来价格或时间点预测，单靠当前上下文无法保证高置信度。",
                "若新闻、公告或财报存在缺口，结论可能偏保守或滞后。",
            ],
        }

    def generate_screener_answer(
        self,
        *,
        query: str,
        optimized_query: str,
        candidates: list[str],
    ) -> dict[str, Any]:
        if not candidates:
            return {
                "summary": f"针对“{query}”，当前候选池里没有足够匹配的股票，建议适当放宽条件或补充行业方向。",
            }
        top = candidates[:3]
        return {
            "summary": f"针对“{query}”，当前更优先关注这几只候选：{'；'.join(top)}。它们是在压缩后的候选池里与条件更接近的标的。",
        }


class ArkLLMProvider:
    provider_name = "ark"
    is_live = True

    def __init__(self, api_key: str, model: str) -> None:
        from volcenginesdkarkruntime import Ark

        self.client = Ark(api_key=api_key)
        self.model = model

    def _run_prompt(self, *, system_text: str, user_text: str) -> str:
        response = self.client.responses.create(
            model=self.model,
            input=[
                {
                    "role": "system",
                    "content": [
                        {
                            "type": "input_text",
                            "text": system_text,
                        }
                    ],
                },
                {
                    "role": "user",
                    "content": [
                        {
                            "type": "input_text",
                            "text": user_text,
                        }
                    ],
                },
            ],
        )
        output_text = getattr(response, "output_text", None)
        if output_text:
            return str(output_text).strip()

        output = getattr(response, "output", None) or []
        chunks: list[str] = []
        for item in output:
            content = getattr(item, "content", None) or []
            for part in content:
                text = getattr(part, "text", None)
                if text:
                    chunks.append(str(text))
        return "".join(chunks).strip()

    def generate_industry_summary(
        self,
        *,
        query: str,
        industry: str,
        symbol: str | None,
        knowledge: list[str],
        facts: list[str],
        sources: list[str],
    ) -> str:
        prompt = (
            "你是一名克制、专业的股票行业研究员。"
            "请基于给定资料生成一句 40 到 90 字的研究摘要。"
            "要求：只输出一句中文，不要分点，不要使用绝对化表述，不要给投资承诺。"
            f"\n用户问题：{query}"
            f"\n行业：{industry}"
            f"\n标的：{symbol or '未指定'}"
            f"\n知识摘要：{'；'.join(knowledge[:3]) or '暂无'}"
            f"\n事实要点：{'；'.join(facts[:4]) or '暂无'}"
            f"\n近期信息：{'；'.join(sources[:3]) or '暂无'}"
        )
        return self._run_prompt(
            system_text="你是一个专业审慎的行业研究助手。",
            user_text=prompt,
        )

    def generate_research_answer(
        self,
        *,
        query: str,
        industry: str,
        symbol: str | None,
        knowledge: list[str],
        facts: list[str],
        sources: list[str],
    ) -> dict[str, Any]:
        prompt = (
            "请只基于给定资料回答用户问题，并输出 JSON。"
            "必须贴着用户问题回答，不要泛泛而谈，不要重复空话。"
            "如果资料不足，请明确指出不足点，但仍给出最有用的判断框架。"
            'JSON 格式: {"summary":"", "analysis":["",""], "conclusion":["",""], "risks":["",""]}'
            f"\n用户问题：{query}"
            f"\n行业：{industry}"
            f"\n标的：{symbol or '未指定'}"
            f"\n事实：{'；'.join(facts[:5]) or '暂无'}"
            f"\n知识：{'；'.join(knowledge[:3]) or '暂无'}"
            f"\n近期信息：{'；'.join(sources[:3]) or '暂无'}"
        )
        text = self._run_prompt(
            system_text="你是一名专业、节制、直接回答问题的股票研究助手。只输出合法 JSON。",
            user_text=prompt,
        )
        payload = _extract_json_payload(text)
        if payload is None:
            raise RuntimeError("模型未返回合法 JSON 研究答案。")
        return payload

    def generate_screener_answer(
        self,
        *,
        query: str,
        optimized_query: str,
        candidates: list[str],
    ) -> dict[str, Any]:
        prompt = (
            "请只基于候选股票列表回答用户的自然语言选股问题，并输出 JSON。"
            "不要发散，不要编造列表外股票。"
            'JSON 格式: {"summary":"", "focus":["",""]}'
            f"\n用户问题：{query}"
            f"\n压缩后的筛选意图：{optimized_query}"
            f"\n候选股票：{' | '.join(candidates[:8]) or '暂无'}"
        )
        text = self._run_prompt(
            system_text="你是一名高压缩、重准确性的选股助手。只输出合法 JSON。",
            user_text=prompt,
        )
        payload = _extract_json_payload(text)
        if payload is None:
            raise RuntimeError("模型未返回合法 JSON 筛选答案。")
        return payload


@dataclass
class UnavailableLLMProvider:
    provider_name: str
    reason: str
    is_live: bool = False

    def generate_industry_summary(
        self,
        *,
        query: str,
        industry: str,
        symbol: str | None,
        knowledge: list[str],
        facts: list[str],
        sources: list[str],
    ) -> str:
        raise RuntimeError(self.reason)

    def generate_research_answer(
        self,
        *,
        query: str,
        industry: str,
        symbol: str | None,
        knowledge: list[str],
        facts: list[str],
        sources: list[str],
    ) -> dict[str, Any]:
        raise RuntimeError(self.reason)

    def generate_screener_answer(
        self,
        *,
        query: str,
        optimized_query: str,
        candidates: list[str],
    ) -> dict[str, Any]:
        raise RuntimeError(self.reason)


def build_llm_provider() -> LLMProvider:
    settings = get_settings()
    provider = settings.llm_provider.lower()
    if provider == "demo" and settings.ark_api_key:
        provider = "ark"
    if provider == "ark":
        if settings.ark_api_key:
            return ArkLLMProvider(api_key=settings.ark_api_key, model=settings.ark_model)
        return UnavailableLLMProvider(provider_name="ark", reason="已选择 Ark，但未配置 `ARK_API_KEY`。")
    if provider == "demo":
        return DemoLLMProvider()
    return UnavailableLLMProvider(provider_name=provider, reason=f"未识别或未配置的大模型 Provider: `{provider}`。")
