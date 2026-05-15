import { NavLink } from "react-router-dom";
import { ReactNode } from "react";
import { useAppStore } from "../../store/appStore";

const navItems = [
  { to: "/", label: "总览" },
  { to: "/stocks", label: "股票查询" },
  { to: "/research", label: "研究问答" },
  { to: "/portfolio", label: "持仓规划" },
  { to: "/screener", label: "股票筛选" },
  { to: "/system", label: "系统状态" },
];

export function AppShell({ children }: { children: ReactNode }) {
  const disclaimer = useAppStore((state) => state.disclaimer);

  return (
    <div className="min-h-screen bg-slate-50">
      <header className="border-b border-slate-200 bg-white">
        <div className="mx-auto flex max-w-7xl items-center justify-between px-6 py-4">
          <div>
            <h1 className="text-xl font-semibold text-slate-900">LeStok</h1>
            <p className="text-sm text-slate-500">股票多 Agent 研究与交易规划辅助系统</p>
          </div>
          <nav className="flex gap-2">
            {navItems.map((item) => (
              <NavLink
                key={item.to}
                to={item.to}
                className={({ isActive }) =>
                  `rounded-xl px-4 py-2 text-sm font-medium ${
                    isActive ? "bg-blue-600 text-white" : "text-slate-600 hover:bg-slate-100"
                  }`
                }
              >
                {item.label}
              </NavLink>
            ))}
          </nav>
        </div>
      </header>
      <main className="mx-auto max-w-7xl px-6 py-6">{children}</main>
      <footer className="border-t border-slate-200 bg-white">
        <div className="mx-auto max-w-7xl px-6 py-4 text-xs leading-6 text-slate-500">{disclaimer}</div>
      </footer>
    </div>
  );
}
