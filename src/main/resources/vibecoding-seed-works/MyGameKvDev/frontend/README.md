# frontend

静态前端目录（无构建框架），通过 **`fetch`** 调用本仓库 **HTTP 账本桥**（`archive_http_bridge`）。

## 页面

| 文件 | 说明 |
|------|------|
| `bridge_test.html` | 账本层监控：PutAppend / Get、M1 快捷流程等（与 `styles.css` 同目录） |
| `map.html` | **沙盘地图**：按 `territory/...` 的 `owner` 着色；**`POST /api/mget`** 批量拉取城池键；领主区块中心**圆形头像**（`lord_avatar_urls.json`）；割地后「刷新全图着色」 |
| `lord_avatar_urls.json` | 领主名 → 头像 URL（如百度百科摘要图）；外链图片加载**不设** `crossOrigin="anonymous"`，避免无 CORS 的 CDN 加载失败 |
| `slg-theme.css` | 沙盘页样式（由桥提供 `/slg-theme.css`） |

## 访问方式

1. **推荐**：在项目根目录启动 `bin/archive_http_bridge`，浏览器访问 `http://127.0.0.1:8765/map`（见 `docs/服务启动命令手册.md`）。
2. 仅静态打开 HTML 时无法调用同源 `/api/*`，联调请使用方式 1。

## 相关文档

- `docs/架构与实现导览.md` §5（沙盘前端要点）
- `docs/服务启动命令手册.md`（HTTP 路径、沙盘初始化）
