import { create } from "zustand";

type AppState = {
  disclaimer:
    | string
    | "所有内容仅为数据参考与研究辅助信息，不构成任何投资建议、买卖依据或投资咨询意见。市场有风险，投资需谨慎。";
  setDisclaimer: (value: string) => void;
};

export const useAppStore = create<AppState>((set) => ({
  disclaimer:
    "所有内容仅为数据参考与研究辅助信息，不构成任何投资建议、买卖依据或投资咨询意见。市场有风险，投资需谨慎。",
  setDisclaimer: (value) => set({ disclaimer: value }),
}));
