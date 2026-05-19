const currentUser = {
  loggedIn: false,
  id: null,
  username: "游客",
  role: "guest",
  token: null,
};

let works = [];
let recommendedWorks = [];
let hotWorks = [];

const API_BASE = window.location.pathname.startsWith("/api") ? "/api" : "http://localhost:8080/api";
async function apiRequest(path, options = {}) {
  const token = currentUser.token || localStorage.getItem("vibeToken");
  const { headers: customHeaders = {}, ...fetchOptions } = options;
  const response = await fetch(`${API_BASE}${path}`, {
    ...fetchOptions,
    headers: {
      Accept: "application/json",
      ...(options.body instanceof FormData ? {} : { "Content-Type": "application/json" }),
      ...(token ? { Authorization: `Bearer ${token}` } : {}),
      ...customHeaders,
    },
  });

  const text = await response.text();
  const payload = text ? JSON.parse(text) : null;
  if (!response.ok || (payload && payload.code && payload.code !== 200)) {
    throw new Error(payload?.message || `请求失败：${response.status}`);
  }
  return payload?.data ?? payload;
}

function splitTags(tags) {
  if (Array.isArray(tags)) return tags.filter(Boolean);
  return String(tags || "未分类")
    .split(/[,，]/)
    .map((tag) => tag.trim())
    .filter(Boolean)
    .slice(0, 4);
}

function mapWork(apiWork) {
  const title = apiWork.title || "未命名作品";
  const author = apiWork.nickname || apiWork.username || `用户 ${apiWork.userId || "-"}`;
  if (apiWork.isLiked) state.liked.add(Number(apiWork.id));
  if (apiWork.isFavorited) state.saved.add(Number(apiWork.id));
  return {
    id: apiWork.id,
    userId: apiWork.userId,
    title,
    summary: apiWork.content || "这个作品还没有填写简介。",
    tags: splitTags(apiWork.tags),
    author,
    likes: apiWork.likeCount || 0,
    saves: apiWork.favoriteCount || 0,
    viewCount: apiWork.viewCount || 0,
    comments: [],
    avatar: apiWork.avatar || "",
    cover: apiWork.coverUrl || "",
    previewUrl: apiWork.previewUrl || "",
    openUrl: apiWork.openUrl || apiWork.previewUrl || "",
    runtimeType: apiWork.runtimeType || "",
    height: 280 + (Number(apiWork.id || 0) % 4) * 35,
    raw: apiWork,
  };
}

function mapComment(apiComment) {
  return {
    id: apiComment.id,
    userId: apiComment.userId,
    user: apiComment.nickname || apiComment.username || `用户 ${apiComment.userId || "-"}`,
    text: apiComment.content || "",
    avatar: apiComment.avatar,
  };
}

async function loadWorks({ mode = "list" } = {}) {
  state.loading = true;
  state.backendMessage = "";
  render();

  try {
    const params = new URLSearchParams({
      page: "1",
      size: "50",
    });
    if (state.query) params.set("keyword", state.query);
    if (state.filter !== "all") params.set("tag", state.filter);
    if (mode === "hot") {
      hotWorks = (await apiRequest("/works/hot")).content.map(mapWork);
      works = hotWorks;
    } else if (mode === "recommend") {
      works = (await apiRequest("/works/recommend")).content.map(mapWork);
    } else {
      works = (await apiRequest(`/works?${params.toString()}`)).content.map(mapWork);
    }
  } catch (error) {
    console.warn(error);
    state.backendMessage = error.message || "后端数据读取失败。";
    works = [];
  } finally {
    state.loading = false;
    render();
  }
}

async function loadRecommend() {
  state.recommendLoading = true;
  state.recommendMessage = "";
  render();

  try {
    recommendedWorks = (await apiRequest(`/ai/recommend${state.query ? `?keyword=${encodeURIComponent(state.query)}` : ""}`, {
      method: "POST",
      headers: currentUser.id ? { userId: String(currentUser.id) } : {},
    })).content.map(mapWork);
  } catch (error) {
    console.warn(error);
    state.recommendMessage = "AI 推荐接口暂时不可用";
    recommendedWorks = [];
  } finally {
    state.recommendLoading = false;
    render();
  }
}

async function loadHotWorks() {
  try {
    hotWorks = (await apiRequest("/works/hot")).content.map(mapWork);
  } catch (error) {
    console.warn(error);
    hotWorks = [];
  } finally {
    render();
  }
}

async function loadTokenData() {
  state.tokenLoading = true;
  state.tokenMessage = "";
  render();
  try {
    state.tokenEvent = await apiRequest("/token-events/current", {
      headers: currentUser.id ? { userId: String(currentUser.id) } : {},
    });
    state.tokenClaimed = Boolean(state.tokenEvent.claimed);
    if (currentUser.id) {
      state.userTokens = await apiRequest("/users/me/tokens", {
        headers: { userId: String(currentUser.id) },
      });
    }
  } catch (error) {
    console.warn(error);
    state.tokenMessage = error.message || "Token 活动接口暂时不可用";
  } finally {
    state.tokenLoading = false;
    render();
  }
}

async function loadAdminData() {
  state.adminLoading = true;
  state.adminMessage = "";
  render();
  try {
    const [overview, traffic, kafka, redis, mysql, pending, logs] = await Promise.all([
      apiRequest("/admin/overview"),
      apiRequest("/admin/metrics/traffic"),
      apiRequest("/admin/metrics/kafka"),
      apiRequest("/admin/metrics/redis"),
      apiRequest("/admin/metrics/mysql"),
      apiRequest("/admin/works/pending"),
      apiRequest("/admin/logs"),
    ]);
    state.admin = { overview, traffic, kafka, redis, mysql, pending, logs };
  } catch (error) {
    console.warn(error);
    state.adminMessage = error.message || "管理员监控接口暂时不可用";
  } finally {
    state.adminLoading = false;
    render();
  }
}

async function loadAiAssistForPublish(title = "", content = "") {
  state.ai.message = "";
  try {
    const [tags, summary, task] = await Promise.all([
      apiRequest("/ai/tags", {
        method: "POST",
        body: JSON.stringify({ title, content }),
      }),
      apiRequest("/ai/summary", {
        method: "POST",
        body: JSON.stringify({ title, content }),
      }),
      apiRequest("/agents/tasks", {
        method: "POST",
        headers: currentUser.id ? { userId: String(currentUser.id) } : {},
        body: JSON.stringify({
          title: title || "发布页内容分析",
          instruction: content || "根据当前作品草稿生成标签和摘要",
          type: "publish-assist",
        }),
      }),
    ]);
    const taskStatus = await apiRequest(`/agents/tasks/${task.id}`);
    state.ai.tags = tags;
    state.ai.summary = summary.summary || "";
    state.ai.task = taskStatus.task || taskStatus || task;
    state.ai.message = "AI 扩展接口已调用";
  } catch (error) {
    console.warn(error);
    state.ai.message = error.message || "AI 扩展接口暂时不可用";
  } finally {
    render();
  }
}

async function loadCodeReview(workId, { renderModal = false } = {}) {
  if (!workId) return null;
  try {
    const review = await apiRequest(`/agents/tasks/code-review/${workId}`);
    state.codeReviews[workId] = review;
    if (renderModal) renderCodeReviewPanel(workId);
    return review;
  } catch (error) {
    console.warn(error);
    const review = {
      workId,
      status: "FAILED",
      result: error.message || "代码审查状态读取失败",
    };
    state.codeReviews[workId] = review;
    if (renderModal) renderCodeReviewPanel(workId);
    return review;
  }
}

function startCodeReviewPolling(workId) {
  window.clearInterval(startCodeReviewPolling.timer);
  let attempts = 0;
  startCodeReviewPolling.timer = window.setInterval(async () => {
    attempts += 1;
    const review = await loadCodeReview(workId, { renderModal: true });
    if (!review || ["COMPLETED", "FAILED", "FALLBACK"].includes(review.status) || attempts >= 60) {
      window.clearInterval(startCodeReviewPolling.timer);
    }
  }, 2500);
}

async function loadSavedUser() {
  const token = localStorage.getItem("vibeToken");
  const id = localStorage.getItem("vibeUserId");
  if (!id && !token) return;
  try {
    currentUser.token = token;
    const user = token ? await apiRequest("/auth/me") : await apiRequest(`/user/${id}`);
    currentUser.loggedIn = true;
    currentUser.id = user.id;
    currentUser.username = user.nickname || user.username;
    currentUser.role = user.username === "admin" ? "admin" : "creator";
  } catch {
    localStorage.removeItem("vibeUserId");
    localStorage.removeItem("vibeToken");
    currentUser.token = null;
  }
}

const state = {
  route: "feed",
  filter: "all",
  query: "",
  loading: false,
  recommendLoading: false,
  tokenLoading: false,
  adminLoading: false,
  backendMessage: "",
  recommendMessage: "",
  tokenMessage: "",
  adminMessage: "",
  liked: new Set(),
  saved: new Set(),
  tokenClaimed: false,
  tokenEvent: null,
  tokenOrder: null,
  userTokens: null,
  admin: null,
  codeReviews: {},
  ai: {
    tags: [],
    summary: "",
    task: null,
    message: "",
  },
  fileProbe: {
    file: null,
    url: "",
    message: "",
  },
};

const viewRoot = document.querySelector("#viewRoot");
const globalSearch = document.querySelector("#globalSearch");
const workModal = document.querySelector("#workModal");
const workModalContent = document.querySelector("#workModalContent");
const authModal = document.querySelector("#authModal");
const authorModal = document.querySelector("#authorModal");
const authorModalContent = document.querySelector("#authorModalContent");
const authForm = document.querySelector("#authForm");
const authTitle = document.querySelector("#authTitle");
const authSubmit = document.querySelector("#authSubmit");
const authHint = document.querySelector("#authHint");
const authTabs = document.querySelectorAll("[data-auth-mode]");
const toast = document.querySelector("#toast");

let authMode = "login";

function avatarForUser(user) {
  return user?.avatar || "";
}

function icon(name, size = 16) {
  return `<i data-lucide="${name}" style="width:${size}px;height:${size}px"></i>`;
}

function filteredWorks() {
  return works.filter((work) => {
    const inFilter = state.filter === "all" || work.tags.includes(state.filter);
    const text = `${work.title} ${work.summary} ${work.author} ${work.tags.join(" ")}`.toLowerCase();
    return inFilter && text.includes(state.query.toLowerCase());
  });
}

function render() {
  document.querySelectorAll("[data-route]").forEach((button) => {
    button.classList.toggle("active", button.dataset.route === state.route);
  });
  document.querySelectorAll(".admin-link").forEach((button) => {
    button.hidden = currentUser.role !== "admin";
  });

  if (state.route === "admin" && currentUser.role !== "admin") {
    state.route = "feed";
  }

  const routes = {
    feed: renderFeed,
    search: renderSearch,
    publish: renderPublish,
    hot: renderHot,
    token: renderToken,
    profile: renderProfile,
    admin: renderAdmin,
  };

  viewRoot.innerHTML = routes[state.route]();
  bindRouteForms();
  renderUser();
  lucide.createIcons();
}

function renderUser() {
  document.querySelector("#sideUserName").textContent = currentUser.loggedIn ? currentUser.username : "未登录";
  document.querySelector("#sideUserRole").textContent = currentUser.loggedIn ? "创作者账号" : "游客模式";
  document.querySelector("#loginButton span").textContent = currentUser.loggedIn ? currentUser.username : "登录";
}

function setAuthMode(mode) {
  authMode = mode;
  const isLogin = mode === "login";
  authTitle.textContent = isLogin ? "登录 Vibe Coding" : "注册 Vibe Coding";
  authSubmit.innerHTML = isLogin ? `${icon("log-in")}进入社区` : `${icon("user-plus")}创建账号`;
  authHint.textContent = isLogin
    ? "默认种子账号：admin / 123456，普通用户 lin、mia、chen、ava、noah 密码也是 123456。"
    : "注册会创建新的普通用户；已有账号请切回登录。";
  document.querySelectorAll(".register-only").forEach((node) => {
    node.hidden = isLogin;
  });
  authTabs.forEach((tab) => {
    tab.classList.toggle("active", tab.dataset.authMode === mode);
  });
  if (window.lucide) lucide.createIcons();
}

function renderFeed() {
  return `
    <section class="hero">
      <div class="hero-copy">
        <span class="eyebrow">今日灵感</span>
        <h1>把正在构建的想法，变成能被看见的作品。</h1>
        <p>发现作品、记录过程、讨论实现细节。作品流、详情、发布和用户注册已经接入本地后端。</p>
        <div class="hero-actions">
          <button class="primary-btn" type="button" data-scroll-target="feedGrid">${icon("wand-sparkles")}浏览作品</button>
          <button class="ghost-btn" type="button" data-random-work>${icon("shuffle")}随机灵感</button>
        </div>
      </div>
      <div class="hero-panel">
        <div class="glass-card">
          <span class="eyebrow">实时动态</span>
          <h2 id="pulseText">作品数据正在从后端实时读取</h2>
          <p>Kafka 当前按配置关闭；打开后可承接注册、评论、点赞和秒杀事件。</p>
        </div>
        <div class="metric-row">
          <span><strong>${works.length}</strong>作品</span>
          <span><strong>42</strong>作者</span>
          <span><strong>7</strong>专题</span>
        </div>
      </div>
    </section>
    ${renderFilters()}
    ${renderBackendNotice()}
    <section class="content-layout">
      <div class="feed" id="feedGrid">${renderWorkCards(filteredWorks())}</div>
      <aside class="insight-panel">
        ${renderHotMini()}
        ${renderRecommendMini()}
        <section class="panel-block">
          <div class="panel-title"><h2>热门标签</h2>${icon("hash", 18)}</div>
          <div class="tag-cloud">${[...new Set(works.flatMap((work) => work.tags))].map((tag) => `<button class="tag plain-button" type="button" data-cloud-filter="${tag}">${tag}</button>`).join("")}</div>
        </section>
      </aside>
    </section>
  `;
}

function renderFilters() {
  const filters = ["all", ...new Set(works.flatMap((work) => work.tags))].slice(0, 8);
  return `
    <section class="filters" aria-label="作品筛选">
      ${filters.map((filter) => `<button class="filter ${state.filter === filter ? "active" : ""}" type="button" data-filter="${filter}">${filter === "all" ? "全部" : filter}</button>`).join("")}
    </section>
  `;
}

function renderBackendNotice() {
  if (state.loading) {
    return `<section class="panel-block"><div class="panel-title"><h2>正在同步后端数据</h2>${icon("loader-circle", 20)}</div></section>`;
  }
  if (!state.backendMessage) return "";
  return `<section class="panel-block"><div class="panel-title"><h2>${state.backendMessage}</h2>${icon("info", 20)}</div></section>`;
}

function renderWorkCards(items) {
  if (!items.length) {
    return `<section class="panel-block"><div class="panel-title"><h2>没有匹配作品</h2>${icon("search-x", 20)}</div><p class="muted">换个关键词试试看。</p></section>`;
  }

  return items
    .map((work, index) => {
      const liked = state.liked.has(work.id);
      const saved = state.saved.has(work.id);
      return `
        <article class="work-card" style="animation-delay:${index * 70}ms">
          <button class="cover" style="--cover-height:${work.height}px" data-open-work="${work.id}" aria-label="查看 ${work.title}">
            ${work.cover ? `<img src="${work.cover}" alt="${work.title}" />` : `<div class="cover-placeholder">${icon("image", 28)}<span>等待后端封面</span></div>`}
            <span class="badge">${work.tags[0]}</span>
          </button>
          <div class="card-body">
            <h3>${work.title}</h3>
            <p>${work.summary}</p>
            <div class="tag-row">${work.tags.map((tag) => `<span class="tag">${tag}</span>`).join("")}</div>
            <div class="card-actions">
              <button class="author-button" type="button" data-author="${work.author}" data-author-id="${work.userId || ""}">
                ${work.avatar ? `<img class="avatar" alt="${work.author}" src="${work.avatar}" />` : `<span class="avatar empty-avatar">${icon("user-round", 14)}</span>`}
                ${work.author}
              </button>
              <span class="reaction-row">
                <button class="reaction ${liked ? "active" : ""}" type="button" data-like="${work.id}">${icon("heart")} ${work.likes}</button>
                <button class="reaction ${saved ? "active" : ""}" type="button" data-save="${work.id}">${icon("bookmark")} ${work.saves}</button>
              </span>
            </div>
          </div>
        </article>
      `;
    })
    .join("");
}

function renderSearch() {
  const results = filteredWorks();
  return `
    <section class="page-head">
      <span class="eyebrow">Search</span>
      <h1>搜索作品和创作者</h1>
      <p>搜索已经接入 GET /api/works?keyword=...，后续可以继续独立拆成搜索服务。</p>
    </section>
    <section class="two-column">
      <div>
        <div class="form-card">
          <label>关键词
            <input id="localSearch" value="${state.query}" placeholder="例如 Kafka、AI Agent、Zhao" />
          </label>
          ${renderFilters()}
        </div>
        <div class="feed" style="margin-top:18px">${renderWorkCards(results)}</div>
      </div>
      <aside class="side-stack">
        <section class="panel-block">
          <div class="panel-title"><h2>搜索建议</h2>${icon("lightbulb", 18)}</div>
          <p class="muted">当前后端列表接口已支持关键词和标签参数。</p>
        </section>
        ${renderHotMini()}
      </aside>
    </section>
  `;
}

function renderPublish() {
  return `
    <section class="page-head">
      <span class="eyebrow">Studio</span>
      <h1>发布作品</h1>
      <p>可以发布图文作品，也可以上传 ZIP 项目包；项目包会生成可点击体验入口。</p>
    </section>
    <section class="two-column">
      <form class="form-card" id="publishForm">
        <h2>作品信息</h2>
        <label>标题<input name="title" required placeholder="例如：我的 AI Agent 任务板" /></label>
        <label>简介<textarea name="summary" required placeholder="说说这个作品解决了什么问题"></textarea></label>
        <label>标签<input name="tags" placeholder="Spring Boot, AI Agent, 前端" /></label>
        <button class="ghost-btn" type="button" data-ai-assist>${icon("sparkles")}AI 生成标签和摘要</button>
        <div class="upload-drop">
          <span>${icon("image-plus", 22)} 选择封面图片</span>
          <input name="cover" type="file" accept="image/*" />
        </div>
        <div class="upload-drop project-upload">
          <span>${icon("package-plus", 22)} 上传完整项目 ZIP</span>
          <input name="project" type="file" accept=".zip,application/zip,application/x-zip-compressed" />
          <small>支持 dist/index.html、frontend/index.html、web/index.html 等入口。</small>
        </div>
        <button class="primary-btn" type="submit">${icon("send")}发布到作品流</button>
      </form>
      <aside class="side-stack">
        <section class="panel-block">
          <div class="panel-title"><h2>发布后动作</h2>${icon("workflow", 18)}</div>
          <p class="muted">保存作品 -> 上传封面 -> 写 ES 索引。Kafka 当前关闭，开启后可发送发布事件。</p>
        </section>
        ${renderFileProbe()}
        <section class="panel-block">
          <div class="panel-title"><h2>AI 内容助手</h2>${icon("bot", 18)}</div>
          <p class="muted">${state.ai.message || "可真实调用 /api/ai/tags、/api/ai/summary 和 /api/agents/tasks。"}</p>
          <div class="tag-row">${state.ai.tags.map((tag) => `<span class="tag">${tag}</span>`).join("")}</div>
          ${state.ai.summary ? `<p class="muted">${state.ai.summary}</p>` : ""}
          ${state.ai.task ? `<p class="muted">Agent 任务：${state.ai.task.status || "CREATED"}</p>` : ""}
        </section>
      </aside>
    </section>
  `;
}

function renderHot() {
  const ranked = hotWorks;
  return `
    <section class="page-head">
      <span class="eyebrow">Trending</span>
      <h1>热榜</h1>
      <p>热榜已接入 GET /api/works/hot，当前后端按点赞和浏览量排序。</p>
    </section>
    <section class="rank-list">
      ${
        ranked.length
          ? ranked
              .map(
                (work, index) => `
        <article class="rank-item">
          <span class="rank-index">${index + 1}</span>
          <div>
            <button class="plain-button" type="button" data-open-work="${work.id}"><strong>${work.title}</strong></button>
            <p class="muted">${work.summary}</p>
          </div>
          <span class="hot-score">${work.likes + work.saves * 2 + work.comments.length * 12} 热度</span>
        </article>
      `,
              )
              .join("")
          : `<section class="panel-block"><p class="muted">暂无后端热榜数据。</p></section>`
      }
    </section>
  `;
}

function renderToken() {
  const event = state.tokenEvent;
  const total = event?.totalStock || 0;
  const remaining = event?.remainingStock ?? 0;
  const soldPercent = total ? Math.max(0, Math.min(100, Math.round(((total - remaining) / total) * 100))) : 0;
  const balance = state.userTokens?.balance ?? 0;
  return `
    <section class="page-head">
      <span class="eyebrow">Token Flash Sale</span>
      <h1>Token 秒杀活动</h1>
      <p>已接入活动、库存、领取、订单和我的 Token 余额接口。</p>
    </section>
    ${state.tokenMessage ? `<section class="panel-block"><p class="muted">${state.tokenMessage}</p></section>` : ""}
    <section class="token-hero">
      <div class="token-card featured">
        <span class="eyebrow">限量体验券</span>
        <h2>${event?.name || "等待后端活动数据"}</h2>
        <p>${event?.description || "当前没有可展示的活动信息。"}</p>
        <div class="countdown" id="countdown">
          <span><strong>00</strong>时</span>
          <span><strong>12</strong>分</span>
          <span><strong>48</strong>秒</span>
        </div>
        <div class="progress"><span style="width:${soldPercent}%"></span></div>
        <p class="muted">剩余 ${remaining} / ${total}，每份 ${event?.tokenAmount || 0} Token</p>
        <button class="primary-btn" type="button" data-claim-token ${!event || state.tokenLoading || state.tokenClaimed ? "disabled" : ""}>${icon("zap")}${state.tokenClaimed ? "已领取" : "立即秒杀"}</button>
      </div>
      <aside class="side-stack">
        <section class="token-card">
          <h2>我的 Token</h2>
          <p class="muted">当前余额 <strong>${balance}</strong>，成功后会写入流水。</p>
          ${state.tokenOrder ? `<p class="muted">最近订单：${state.tokenOrder.orderNo || state.tokenOrder.id} / ${state.tokenOrder.status}</p>` : ""}
        </section>
        <section class="token-card">
          <h2>技术要点</h2>
          <p class="muted">Redis 扣库存、Redisson 防重复、MySQL 保存订单和 Token 流水。</p>
        </section>
      </aside>
    </section>
  `;
}

function renderProfile() {
  const myWorks = currentUser.id ? works.filter((work) => work.userId === currentUser.id) : [];
  return `
    <section class="page-head">
      <span class="eyebrow">Profile</span>
      <h1>我的主页</h1>
    </section>
    <section class="profile-grid">
      <div class="profile-card profile-hero">
        <div class="profile-avatar-empty">${icon("user-round", 32)}</div>
        <div>
          <h2>${currentUser.loggedIn ? currentUser.username : "未登录用户"}</h2>
          <p class="muted">${currentUser.loggedIn ? "正在构建 Vibe Coding 作品社区" : "登录后查看作品、收藏和关注。"}</p>
          <div class="stat-row">
            <span class="stat-pill"><strong>${myWorks.length}</strong>作品</span>
            <span class="stat-pill"><strong>${state.saved.size}</strong>收藏</span>
            <span class="stat-pill"><strong>8</strong>关注</span>
          </div>
        </div>
      </div>
      <aside class="side-stack">
        <section class="panel-block">
          <div class="panel-title"><h2>账号动作</h2>${icon("settings", 18)}</div>
          <div class="button-row">
            <button class="ghost-btn" type="button" data-open-login>${icon("log-in")}登录</button>
            <button class="ghost-btn" type="button" data-route="publish">${icon("plus")}发布</button>
            ${currentUser.loggedIn ? `<button class="ghost-btn danger" type="button" data-logout>${icon("log-out")}退出</button>` : ""}
          </div>
        </section>
        ${
          currentUser.loggedIn
            ? `<form class="panel-block compact-form" id="profileForm">
                <div class="panel-title"><h2>资料编辑</h2>${icon("id-card", 18)}</div>
                <input name="nickname" value="${escapeAttr(currentUser.username)}" placeholder="昵称" />
                <input name="bio" placeholder="一句简介" />
                <input name="email" type="email" placeholder="邮箱" />
                <button class="ghost-btn" type="submit">${icon("save")}保存资料</button>
              </form>`
            : ""
        }
      </aside>
    </section>
    <section class="section-title" style="margin-top:22px"><h2>我的作品</h2></section>
    <div class="feed">${renderWorkCards(myWorks)}</div>
  `;
}

function renderAdmin() {
  const admin = state.admin;
  const overview = admin?.overview || {};
  const cards = [
    ["用户数", overview.users ?? "-", "user-round-check"],
    ["作品数", overview.works ?? "-", "square-pen"],
    ["文件数", overview.files ?? "-", "database"],
    ["待审核", overview.pendingWorks ?? "-", "activity"],
  ];
  const trafficPoints = admin?.traffic?.points || [];
  const maxRequests = Math.max(...trafficPoints.map((point) => Number(point.requests || 0)), 1);
  const logs = admin?.logs || [];
  return `
    <section class="page-head">
      <span class="eyebrow">Admin</span>
      <h1>管理员监控</h1>
      <p>已接入总览、请求趋势、Kafka、Redis、MySQL、审核队列和系统事件。</p>
    </section>
    ${state.adminMessage ? `<section class="panel-block"><p class="muted">${state.adminMessage}</p></section>` : ""}
    <section class="admin-grid">
      ${cards
        .map(
          ([label, value, iconName]) => `
        <article class="admin-card">
          <div class="panel-title"><h3>${label}</h3>${icon(iconName, 20)}</div>
          <strong style="font-size:32px">${value}</strong>
        </article>
      `,
        )
        .join("")}
    </section>
    <section class="two-column" style="margin-top:22px">
      <article class="admin-card">
        <div class="panel-title"><h3>请求趋势</h3>${icon("bar-chart-3", 20)}</div>
        <div class="chart">${trafficPoints.length ? trafficPoints.map((point) => `<span class="bar" title="${point.time || ""}" style="height:${Math.max(18, Math.round((Number(point.requests || 0) / maxRequests) * 110))}px"></span>`).join("") : `<p class="muted">等待请求趋势数据。</p>`}</div>
        <p class="muted">Kafka：${admin?.kafka?.enabled ? "已启用" : "未启用"} / Redis：${admin?.redis?.ping || "-"} / MySQL 用户行：${admin?.mysql?.userRows ?? "-"}</p>
      </article>
      <article class="admin-card">
        <div class="panel-title"><h3>系统事件</h3>${icon("terminal", 20)}</div>
        ${
          logs.length
            ? logs.map((log) => `<div class="log-line"><span>${log.message}</span><strong>${log.level}</strong></div>`).join("")
            : `<p class="muted">正在等待管理员接口数据。</p>`
        }
      </article>
    </section>
    <section class="admin-card" style="margin-top:22px">
      <div class="panel-title"><h3>待审核作品</h3>${icon("badge-check", 20)}</div>
      ${
        admin?.pending?.length
          ? admin.pending.map((work) => `<div class="log-line"><span>${work.title}</span><span><button class="ghost-btn" type="button" data-admin-approve="${work.id}">通过</button><button class="ghost-btn danger" type="button" data-admin-reject="${work.id}">拒绝</button></span></div>`).join("")
          : `<p class="muted">暂无待审核作品。</p>`
      }
    </section>
  `;
}

function renderHotMini() {
  const top = (hotWorks.length ? hotWorks : works).slice(0, 3);
  return `
    <section class="panel-block">
      <div class="panel-title"><h2>热榜 Top 3</h2>${icon("flame", 18)}</div>
      <div class="mini-list">
        ${top.length ? top.map((work, index) => `<button class="mini-work plain-button" type="button" data-open-work="${work.id}"><span class="rank-index">${index + 1}</span><span>${work.title}</span><strong>${work.likes}</strong></button>`).join("") : `<p class="muted">暂无后端热榜数据。</p>`}
      </div>
    </section>
  `;
}

function renderRecommendMini() {
  const items = recommendedWorks.length ? recommendedWorks.slice(0, 4) : works.slice(0, 4);
  return `
    <section class="panel-block">
      <div class="panel-title">
        <h2>推荐作品</h2>
        <button class="icon-btn mini-icon" type="button" data-refresh-recommend title="刷新推荐">${icon("refresh-cw", 16)}</button>
      </div>
      ${state.recommendMessage ? `<p class="muted">${state.recommendMessage}</p>` : ""}
      <div class="mini-list">
        ${
          state.recommendLoading
            ? `<p class="muted">正在读取推荐接口...</p>`
            : items.length
              ? items.map((work) => `<button class="mini-work plain-button" type="button" data-open-work="${work.id}"><span>${work.title}</span><strong>${work.likes}</strong></button>`).join("")
              : `<p class="muted">暂无后端推荐数据。</p>`
        }
      </div>
    </section>
  `;
}

function renderFileProbe() {
  const file = state.fileProbe.file;
  return `
    <section class="panel-block">
      <div class="panel-title"><h2>文件接口验证</h2>${icon("file-search", 18)}</div>
      <form class="compact-form" id="fileProbeForm">
        <input name="file" type="file" required />
        <button class="ghost-btn" type="submit">${icon("upload")}上传并读取</button>
      </form>
      ${
        file
          ? `<div class="api-result">
              <span>文件ID <strong>${file.id}</strong></span>
              <span>${file.originalName || file.fileName}</span>
              <span>${Math.round((file.fileSize || 0) / 1024)} KB</span>
              <div class="button-row">
                <button class="ghost-btn" type="button" data-file-meta="${file.id}">${icon("database")}元信息</button>
                <button class="ghost-btn" type="button" data-file-url="${file.id}">${icon("link")}URL</button>
                <button class="ghost-btn" type="button" data-file-thumb="${file.id}">${icon("image")}缩略图</button>
              </div>
            </div>`
          : `<p class="muted">这里会真实调用上传、文件详情、文件 URL 和缩略图接口。</p>`
      }
      ${state.fileProbe.url ? `<a class="file-link" href="${state.fileProbe.url}" target="_blank" rel="noreferrer">${state.fileProbe.url}</a>` : ""}
      ${state.fileProbe.message ? `<p class="muted">${state.fileProbe.message}</p>` : ""}
    </section>
  `;
}

async function openWork(id) {
  let work = works.find((item) => item.id === Number(id));
  if (!work) return;
  let review = state.codeReviews[Number(id)] || null;
  try {
    work = mapWork(await apiRequest(`/works/${id}`, {
      headers: currentUser.id ? { userId: String(currentUser.id) } : {},
    }));
    const [previewInfo, comments, codeReview] = await Promise.allSettled([
      apiRequest(`/works/${id}/preview`),
      apiRequest(`/works/${id}/comments`),
      loadCodeReview(Number(id)),
    ]);
    if (previewInfo.status === "fulfilled" && previewInfo.value?.previewUrl) {
      work.previewUrl = previewInfo.value.previewUrl;
      work.openUrl = previewInfo.value.openUrl || previewInfo.value.previewUrl;
      work.runtimeType = previewInfo.value.type || work.runtimeType;
    }
    if (comments.status === "fulfilled") {
      work.comments = comments.value.map(mapComment);
    }
    if (codeReview.status === "fulfilled") {
      review = codeReview.value;
    }
    const index = works.findIndex((item) => item.id === work.id);
    if (index >= 0) works[index] = { ...works[index], ...work };
  } catch (error) {
    console.warn(error);
    showToast("作品详情接口暂时不可用，显示当前缓存");
  }

  const preview = work.previewUrl
    ? `<iframe class="preview-frame" title="${work.title}" src="${work.previewUrl}"></iframe>`
    : `<div class="empty-preview"><span class="eyebrow">${work.tags[0]}</span><h3>${work.title}</h3><p>正在等待预览接口返回资源。</p></div>`;

  workModalContent.innerHTML = `
    <article class="work-detail">
      <section class="preview-pane">${preview}</section>
      <aside class="detail-side">
        <span class="tag">${work.tags[0]}</span>
        <h2>${work.title}</h2>
        <p class="muted">${work.summary}</p>
        <div class="tag-row">${work.tags.map((tag) => `<span class="tag">${tag}</span>`).join("")}</div>
        <div class="modal-actions">
          ${work.openUrl || work.previewUrl ? `<a class="primary-btn" href="${work.openUrl || work.previewUrl}" target="_blank" rel="noreferrer">${icon("external-link")}新窗口打开</a>` : ""}
          <button class="ghost-btn" type="button" data-share="${work.id}">${icon("share-2")}分享</button>
          ${work.openUrl || work.previewUrl ? `<button class="ghost-btn" type="button" data-refresh-code-review="${work.id}">${icon("bot")}查看审查</button>` : ""}
          <button class="ghost-btn" type="button" data-author="${work.author}" data-author-id="${work.userId || ""}">${icon("user-round")}作者主页</button>
        </div>
        ${renderCodeReviewBox(work.id, review)}
        ${renderWorkManagePanel(work)}
        <div class="card-actions">
          <button class="reaction ${state.liked.has(work.id) ? "active" : ""}" type="button" data-like="${work.id}">${icon("heart")} ${work.likes}</button>
          <button class="reaction ${state.saved.has(work.id) ? "active" : ""}" type="button" data-save="${work.id}">${icon("bookmark")} ${work.saves}</button>
        </div>
        <section class="comment-box">
          <div class="panel-title"><h3>讨论区</h3>${icon("message-circle", 18)}</div>
          <form class="comment-form" data-comment-form="${work.id}">
            <input name="comment" placeholder="说点实现想法..." required />
            <button class="primary-btn" type="submit">${icon("send")}评论</button>
          </form>
          <div class="comment-list" style="margin-top:14px">${renderComments(work)}</div>
        </section>
      </aside>
    </article>
  `;
  workModal.showModal();
  bindRouteForms();
  lucide.createIcons();
  if (review && ["INDEXING", "RUNNING", "NOT_FOUND"].includes(review.status)) {
    startCodeReviewPolling(work.id);
  }
}

function renderCodeReviewBox(workId, review = null) {
  const data = review || state.codeReviews[workId] || { status: "LOADING" };
  const status = data.status || "UNKNOWN";
  const statusText = {
    LOADING: "正在读取审查状态",
    INDEXING: "正在建立代码索引",
    NOT_FOUND: "等待 Agent 创建任务",
    RUNNING: "Agent 正在审查",
    COMPLETED: "审查完成",
    FALLBACK: "模型不可用，已生成本地兜底报告",
    FAILED: "审查失败",
  }[status] || status;
  return `
    <section class="comment-box code-review-box" data-code-review-box="${workId}">
      <div class="panel-title">
        <h3>代码审查 Agent</h3>
        <span class="review-status ${status.toLowerCase()}">${statusText}</span>
      </div>
      ${data.model ? `<p class="muted">模型：${escapeHtml(String(data.model))}</p>` : ""}
      ${data.projectKey ? `<p class="muted">项目：${escapeHtml(String(data.projectKey))}</p>` : ""}
      ${data.result ? `<pre class="review-report">${escapeHtml(String(data.result))}</pre>` : `<p class="muted">上传项目后会自动建立 ES+BM25 索引，并调用大模型生成构建、入口和安全审查报告。</p>`}
    </section>
  `;
}

function renderCodeReviewPanel(workId) {
  const target = document.querySelector(`[data-code-review-box="${workId}"]`);
  if (!target) return;
  target.outerHTML = renderCodeReviewBox(workId, state.codeReviews[workId]);
  lucide.createIcons();
}

function canManageWork(work) {
  return currentUser.id && (currentUser.id === work.userId || currentUser.username === work.author || currentUser.role === "admin");
}

function renderWorkManagePanel(work) {
  if (!canManageWork(work)) {
    return `<section class="comment-box compact-note"><p class="muted">登录为作者后可直接调用修改和删除接口。</p></section>`;
  }

  return `
    <section class="comment-box">
      <div class="panel-title"><h3>作品管理</h3>${icon("settings-2", 18)}</div>
      <form class="compact-form" data-edit-work="${work.id}">
        <input name="title" value="${escapeAttr(work.title)}" required />
        <input name="tags" value="${escapeAttr(work.tags.join(", "))}" />
        <textarea name="summary" required>${escapeHtml(work.summary)}</textarea>
        <div class="button-row">
          <button class="ghost-btn" type="submit">${icon("save")}保存修改</button>
          <button class="ghost-btn danger" type="button" data-delete-work="${work.id}">${icon("trash-2")}删除作品</button>
        </div>
      </form>
    </section>
  `;
}

function escapeHtml(value) {
  return String(value)
    .replaceAll("&", "&amp;")
    .replaceAll("<", "&lt;")
    .replaceAll(">", "&gt;")
    .replaceAll('"', "&quot;");
}

function escapeAttr(value) {
  return escapeHtml(value).replaceAll("'", "&#39;");
}

function renderComments(work) {
  if (!work.comments.length) return `<p class="muted">还没有讨论，来当第一个评论的人。</p>`;
  return work.comments
    .map(
      (comment) => `
      <div class="comment">
        ${comment.avatar ? `<img class="comment-avatar" alt="${comment.user}" src="${comment.avatar}" />` : `<span class="comment-avatar empty-avatar">${icon("user-round", 14)}</span>`}
        <div><strong>${comment.user}</strong><p>${comment.text}</p></div>
        ${
          comment.id && currentUser.id && (currentUser.id === comment.userId || currentUser.role === "admin")
            ? `<button class="icon-btn mini-icon" type="button" data-delete-comment="${comment.id}" data-work-id="${work.id}" title="删除评论">${icon("trash-2", 14)}</button>`
            : ""
        }
      </div>
    `,
    )
    .join("");
}

function updateWorkStat(id, patch) {
  [works, hotWorks, recommendedWorks].forEach((list) => {
    const work = list.find((item) => item.id === id);
    if (work) Object.assign(work, patch);
  });
}

function updateReactionButtons(id) {
  const work = [...works, ...hotWorks, ...recommendedWorks].find((item) => item.id === id);
  if (!work) return;
  document.querySelectorAll(`[data-like="${id}"]`).forEach((button) => {
    button.classList.toggle("active", state.liked.has(id));
    button.innerHTML = `${icon("heart")} ${work.likes}`;
  });
  document.querySelectorAll(`[data-save="${id}"]`).forEach((button) => {
    button.classList.toggle("active", state.saved.has(id));
    button.innerHTML = `${icon("bookmark")} ${work.saves}`;
  });
  if (window.lucide) lucide.createIcons();
}

async function openAuthor(name, userId = null) {
  let user = null;
  let authorWorks = works.filter((work) => work.author === name || (userId && work.userId === Number(userId)));
  let followers = [];
  let following = [];
  if (userId) {
    try {
      const [userResult, worksResult, followersResult, followingResult] = await Promise.allSettled([
        apiRequest(`/users/${userId}`),
        apiRequest(`/users/${userId}/works`),
        apiRequest(`/users/${userId}/followers`),
        apiRequest(`/users/${userId}/following`),
      ]);
      if (userResult.status === "fulfilled") user = userResult.value;
      if (worksResult.status === "fulfilled") authorWorks = worksResult.value.content.map(mapWork);
      if (followersResult.status === "fulfilled") followers = followersResult.value;
      if (followingResult.status === "fulfilled") following = followingResult.value;
    } catch (error) {
      console.warn(error);
    }
  }
  const displayName = user?.nickname || user?.username || name;
  authorModalContent.innerHTML = `
    <section class="author-page">
      <div class="profile-hero">
        ${avatarForUser(user) ? `<img alt="${displayName}" src="${avatarForUser(user)}" />` : `<div class="profile-avatar-empty">${icon("user-round", 32)}</div>`}
        <div>
          <h2>${displayName}</h2>
          <p class="muted">${user?.bio || "这个用户还没有填写简介。"}</p>
          <div class="stat-row">
            <span class="stat-pill"><strong>${followers.length || user?.fansCount || 0}</strong>粉丝</span>
            <span class="stat-pill"><strong>${authorWorks.length || user?.workCount || 0}</strong>作品</span>
            <span class="stat-pill"><strong>${following.length || user?.followCount || 0}</strong>关注</span>
            <span class="stat-pill"><strong>${authorWorks.reduce((sum, work) => sum + work.likes, 0)}</strong>获赞</span>
          </div>
          ${
            userId && currentUser.id && currentUser.id !== Number(userId)
              ? `<div class="button-row"><button class="primary-btn" type="button" data-follow-user="${userId}">${icon("user-plus")}关注</button><button class="ghost-btn" type="button" data-unfollow-user="${userId}">${icon("user-minus")}取消关注</button></div>`
              : ""
          }
        </div>
      </div>
      <div class="mini-list" style="margin-top:18px">${authorWorks.map((work) => `<button class="mini-work plain-button" type="button" data-open-work="${work.id}"><span>${work.title}</span><strong>${work.likes}</strong></button>`).join("") || "<p class='muted'>暂无公开作品。</p>"}</div>
    </section>
  `;
  authorModal.showModal();
  lucide.createIcons();
}

function bindRouteForms() {
  const publishForm = document.querySelector("#publishForm");
  publishForm?.addEventListener("submit", async (event) => {
    event.preventDefault();
    const form = new FormData(publishForm);
    if (!currentUser.id) {
      setAuthMode("login");
      authModal.showModal();
      showToast("请先登录后再发布");
      return;
    }

    try {
      const projectFile = form.get("project");
      if (projectFile instanceof File && projectFile.size > 0) {
        const projectForm = new FormData();
        projectForm.append("title", form.get("title"));
        projectForm.append("summary", form.get("summary"));
        projectForm.append("tags", form.get("tags") || "可运行项目,Vibe Coding");
        projectForm.append("file", projectFile);
        const uploadResult = await apiRequest("/projects/upload", {
          method: "POST",
          headers: { userId: String(currentUser.id) },
          body: projectForm,
        });
        state.route = "feed";
        state.codeReviews[uploadResult.workId] = {
          workId: uploadResult.workId,
          projectKey: uploadResult.projectKey,
          status: uploadResult.reviewStatus || "INDEXING",
        };
        showToast(uploadResult.status === "NEEDS_BUILD" ? "源码项目已上传，Agent 正在审查代码" : "项目已上传，Agent 正在审查代码");
        await loadWorks();
        await openWork(uploadResult.workId);
        startCodeReviewPolling(uploadResult.workId);
        return;
      }

      const coverFile = form.get("cover");
      let coverUrl = "";
      if (coverFile instanceof File && coverFile.size > 0) {
        const uploadForm = new FormData();
        uploadForm.append("file", coverFile);
        const fileInfo = await apiRequest("/files/upload", {
          method: "POST",
          body: uploadForm,
        });
        coverUrl = fileInfo.thumbnailUrl || fileInfo.url;
      }

      await apiRequest("/works", {
        method: "POST",
        headers: { userId: String(currentUser.id) },
        body: JSON.stringify({
          title: form.get("title"),
          content: form.get("summary"),
          coverUrl,
          tags: form.get("tags") || "新作品",
        }),
      });

      state.route = "feed";
      showToast("作品已发布到后端");
      await loadWorks();
    } catch (error) {
      console.error(error);
      showToast(error.message || "发布失败");
    }
  });

  const fileProbeForm = document.querySelector("#fileProbeForm");
  fileProbeForm?.addEventListener("submit", async (event) => {
    event.preventDefault();
    const file = new FormData(fileProbeForm).get("file");
    if (!(file instanceof File) || !file.size) return;

    try {
      const uploadForm = new FormData();
      uploadForm.append("file", file);
      const fileInfo = await apiRequest("/files/upload", {
        method: "POST",
        body: uploadForm,
      });
      const meta = await apiRequest(`/files/${fileInfo.id}`);
      const url = await apiRequest(`/files/${fileInfo.id}/url`);
      state.fileProbe = {
        file: meta,
        url,
        message: "已完成上传、元信息读取和 URL 获取",
      };
      showToast("文件接口调用完成");
      render();
    } catch (error) {
      console.error(error);
      state.fileProbe.message = error.message || "文件接口调用失败";
      showToast(state.fileProbe.message);
      render();
    }
  });

  const localSearch = document.querySelector("#localSearch");
  localSearch?.addEventListener("input", (event) => {
    state.query = event.target.value;
    globalSearch.value = state.query;
    render();
    window.clearTimeout(localSearch.timer);
    localSearch.timer = window.setTimeout(() => loadWorks(), 350);
  });

  const profileForm = document.querySelector("#profileForm");
  profileForm?.addEventListener("submit", async (event) => {
    event.preventDefault();
    const data = new FormData(profileForm);
    try {
      const user = await apiRequest("/users/me", {
        method: "PUT",
        headers: { userId: String(currentUser.id) },
        body: JSON.stringify({
          nickname: data.get("nickname"),
          bio: data.get("bio"),
          email: data.get("email"),
        }),
      });
      currentUser.username = user.nickname || user.username;
      showToast("资料已保存");
      render();
    } catch (error) {
      showToast(error.message || "资料保存失败");
    }
  });

  document.querySelectorAll("[data-comment-form]").forEach((form) => {
    form.addEventListener("submit", async (event) => {
      event.preventDefault();
      const workId = Number(form.dataset.commentForm);
      const value = String(new FormData(form).get("comment") || "").trim();
      if (!workId || !value) return;
      if (!currentUser.id) {
        setAuthMode("login");
        authModal.showModal();
        showToast("登录后评论");
        return;
      }
      try {
        await apiRequest(`/works/${workId}/comments`, {
          method: "POST",
          headers: { userId: String(currentUser.id) },
          body: JSON.stringify({ content: value }),
        });
        form.reset();
        await openWork(workId);
        showToast("评论已发布");
      } catch (error) {
        showToast(error.message || "评论失败");
      }
    });
  });

  document.querySelectorAll("[data-edit-work]").forEach((form) => {
    form.addEventListener("submit", async (event) => {
      event.preventDefault();
      const id = Number(form.dataset.editWork);
      if (!currentUser.id) {
        setAuthMode("login");
        authModal.showModal();
        return;
      }
      const data = new FormData(form);

      try {
        await apiRequest(`/works/${id}`, {
          method: "PUT",
          headers: { userId: String(currentUser.id) },
          body: JSON.stringify({
            title: data.get("title"),
            content: data.get("summary"),
            coverUrl: works.find((work) => work.id === id)?.cover || "",
            tags: data.get("tags") || "未分类",
          }),
        });
        showToast("作品已更新");
        await loadWorks();
        openWork(id);
      } catch (error) {
        showToast(error.message || "修改失败");
      }
    });
  });
}

function showToast(message) {
  toast.textContent = message;
  toast.classList.add("show");
  window.clearTimeout(showToast.timer);
  showToast.timer = window.setTimeout(() => toast.classList.remove("show"), 1800);
}

document.addEventListener("click", async (event) => {
  const button = event.target.closest("button");
  if (!button) return;

  if (button.dataset.route) {
    state.route = button.dataset.route;
    render();
    window.scrollTo({ top: 0, behavior: "smooth" });
    if (state.route === "feed" || state.route === "search") loadWorks();
    if (state.route === "hot") loadWorks({ mode: "hot" });
    if (state.route === "profile" && currentUser.id) loadWorks();
    if (state.route === "token") loadTokenData();
    if (state.route === "admin") {
      if (currentUser.role === "admin") {
        loadAdminData();
      } else {
        showToast("普通用户不能访问监控页");
      }
    }
  }

  if (button.dataset.openWork) openWork(button.dataset.openWork);
  if (button.dataset.author) openAuthor(button.dataset.author, button.dataset.authorId || null);

  if (button.dataset.refreshRecommend !== undefined) {
    loadRecommend();
  }

  if (button.dataset.followUser) {
    if (!currentUser.id) {
      setAuthMode("login");
      authModal.showModal();
      showToast("登录后关注作者");
      return;
    }
    try {
      await apiRequest(`/users/${button.dataset.followUser}/follow`, {
        method: "POST",
        headers: { userId: String(currentUser.id) },
      });
      showToast("已关注作者");
      await openAuthor(button.closest(".author-page")?.querySelector("h2")?.textContent || "作者", button.dataset.followUser);
    } catch (error) {
      showToast(error.message || "关注失败");
    }
  }

  if (button.dataset.unfollowUser) {
    if (!currentUser.id) {
      setAuthMode("login");
      authModal.showModal();
      showToast("登录后取消关注");
      return;
    }
    try {
      await apiRequest(`/users/${button.dataset.unfollowUser}/follow`, {
        method: "DELETE",
        headers: { userId: String(currentUser.id) },
      });
      showToast("已取消关注");
      await openAuthor(button.closest(".author-page")?.querySelector("h2")?.textContent || "作者", button.dataset.unfollowUser);
    } catch (error) {
      showToast(error.message || "取消关注失败");
    }
  }

  if (button.dataset.deleteWork) {
    const id = Number(button.dataset.deleteWork);
    if (!currentUser.id) {
      setAuthMode("login");
      authModal.showModal();
      return;
    }
    try {
      await apiRequest(`/works/${id}`, {
        method: "DELETE",
        headers: { userId: String(currentUser.id) },
      });
      works = works.filter((work) => work.id !== id);
      recommendedWorks = recommendedWorks.filter((work) => work.id !== id);
      hotWorks = hotWorks.filter((work) => work.id !== id);
      workModal.close();
      showToast("作品已删除");
      await loadWorks();
    } catch (error) {
      showToast(error.message || "删除失败");
    }
  }

  if (button.dataset.fileMeta) {
    try {
      const file = await apiRequest(`/files/${button.dataset.fileMeta}`);
      state.fileProbe.file = file;
      state.fileProbe.message = "已重新读取文件元信息";
      showToast("文件元信息已更新");
      render();
    } catch (error) {
      showToast(error.message || "读取文件失败");
    }
  }

  if (button.dataset.fileUrl) {
    try {
      state.fileProbe.url = await apiRequest(`/files/${button.dataset.fileUrl}/url`);
      state.fileProbe.message = "已获取文件访问 URL";
      showToast("文件 URL 已获取");
      render();
    } catch (error) {
      showToast(error.message || "获取 URL 失败");
    }
  }

  if (button.dataset.fileThumb) {
    try {
      await apiRequest(`/files/${button.dataset.fileThumb}/thumbnail`, { method: "POST" });
      state.fileProbe.message = "已提交缩略图生成任务";
      showToast("缩略图任务已提交");
      render();
    } catch (error) {
      showToast(error.message || "缩略图任务失败");
    }
  }

  if (button.dataset.aiAssist !== undefined) {
    const form = document.querySelector("#publishForm");
    const data = new FormData(form);
    await loadAiAssistForPublish(String(data.get("title") || ""), String(data.get("summary") || ""));
    showToast(state.ai.message || "AI 扩展接口已调用");
  }

  if (button.dataset.like) {
    const id = Number(button.dataset.like);
    if (!currentUser.id) {
      setAuthMode("login");
      authModal.showModal();
      showToast("登录后点赞");
      return;
    }
    const nextLiked = !state.liked.has(id);
    try {
      const result = await apiRequest(`/works/${id}/like`, {
        method: nextLiked ? "POST" : "DELETE",
        headers: { userId: String(currentUser.id) },
      });
      nextLiked ? state.liked.add(id) : state.liked.delete(id);
      updateWorkStat(id, { likes: result.likeCount ?? 0 });
      updateReactionButtons(id);
    } catch (error) {
      showToast(error.message || "点赞失败");
    }
  }

  if (button.dataset.save) {
    const id = Number(button.dataset.save);
    if (!currentUser.id) {
      setAuthMode("login");
      authModal.showModal();
      showToast("登录后收藏");
      return;
    }
    const nextSaved = !state.saved.has(id);
    try {
      const result = await apiRequest(`/works/${id}/favorite`, {
        method: nextSaved ? "POST" : "DELETE",
        headers: { userId: String(currentUser.id) },
      });
      nextSaved ? state.saved.add(id) : state.saved.delete(id);
      updateWorkStat(id, { saves: result.favoriteCount ?? 0 });
      updateReactionButtons(id);
    } catch (error) {
      showToast(error.message || "收藏失败");
    }
  }

  if (button.dataset.share) {
    const id = Number(button.dataset.share);
    try {
      await apiRequest(`/works/${id}/share`, { method: "POST" });
      showToast("分享计数已同步");
    } catch (error) {
      showToast(error.message || "分享失败");
    }
  }

  if (button.dataset.refreshCodeReview) {
    const workId = Number(button.dataset.refreshCodeReview);
    state.codeReviews[workId] = {
      ...(state.codeReviews[workId] || {}),
      workId,
      status: "LOADING",
    };
    renderCodeReviewPanel(workId);
    const review = await apiRequest(`/agents/tasks/code-review/${workId}/rerun`, { method: "POST" });
    state.codeReviews[workId] = review;
    renderCodeReviewPanel(workId);
    if (review && ["INDEXING", "RUNNING", "NOT_FOUND"].includes(review.status)) {
      startCodeReviewPolling(workId);
    }
    showToast("已重新触发代码审查");
  }

  if (button.dataset.deleteComment) {
    const commentId = Number(button.dataset.deleteComment);
    const workId = Number(button.dataset.workId);
    try {
      await apiRequest(`/comments/${commentId}`, {
        method: "DELETE",
        headers: { userId: String(currentUser.id) },
      });
      await openWork(workId);
      showToast("评论已删除");
    } catch (error) {
      showToast(error.message || "删除评论失败");
    }
  }

  if (button.dataset.filter) {
    state.filter = button.dataset.filter;
    render();
    loadWorks();
  }

  if (button.dataset.cloudFilter) {
    state.filter = button.dataset.cloudFilter;
    render();
    loadWorks();
  }

  if (button.dataset.closeModal !== undefined) {
    button.closest("dialog").close();
  }

  if (button.dataset.logout !== undefined) {
    try {
      await apiRequest("/auth/logout", { method: "POST" });
    } catch (error) {
      console.warn(error);
    }
    currentUser.loggedIn = false;
    currentUser.id = null;
    currentUser.username = "游客";
    currentUser.role = "guest";
    currentUser.token = null;
    state.liked.clear();
    state.saved.clear();
    localStorage.removeItem("vibeUserId");
    localStorage.removeItem("vibeToken");
    showToast("已退出登录");
    render();
  }

  if (button.dataset.openLogin !== undefined) {
    setAuthMode("login");
    authModal.showModal();
  }

  if (button.dataset.randomWork !== undefined) {
    if (!works.length) {
      showToast("暂无后端作品数据");
      return;
    }
    const work = works[Math.floor(Math.random() * works.length)];
    openWork(work.id);
  }

  if (button.dataset.scrollTarget) {
    document.querySelector(`#${button.dataset.scrollTarget}`)?.scrollIntoView({ behavior: "smooth" });
  }

  if (button.dataset.claimToken !== undefined) {
    if (!currentUser.loggedIn) {
      setAuthMode("login");
      authModal.showModal();
      showToast("登录后参与秒杀");
      return;
    }
    if (state.tokenClaimed) {
      showToast("你已经领取过了");
      return;
    }
    try {
      const event = state.tokenEvent || (await apiRequest("/token-events/current", {
        headers: { userId: String(currentUser.id) },
      }));
      const order = await apiRequest(`/token-events/${event.id}/claim`, {
        method: "POST",
        headers: { userId: String(currentUser.id) },
      });
      state.tokenOrder = await apiRequest(`/token-orders/${order.id}`);
      state.tokenClaimed = true;
      showToast("秒杀成功，订单已创建");
      await loadTokenData();
    } catch (error) {
      showToast(error.message || "秒杀失败");
    }
  }

  if (button.dataset.adminApprove || button.dataset.adminReject) {
    const id = button.dataset.adminApprove || button.dataset.adminReject;
    const action = button.dataset.adminApprove ? "approve" : "reject";
    try {
      await apiRequest(`/admin/works/${id}/${action}`, { method: "POST" });
      showToast(action === "approve" ? "已审核通过" : "已审核拒绝");
      await loadAdminData();
    } catch (error) {
      showToast(error.message || "审核失败");
    }
  }
});

globalSearch.addEventListener("input", (event) => {
  state.query = event.target.value;
  if (state.route !== "search") state.route = "search";
  render();
  window.clearTimeout(globalSearch.timer);
  globalSearch.timer = window.setTimeout(() => loadWorks(), 350);
});

document.querySelector("#loginButton").addEventListener("click", () => {
  setAuthMode("login");
  authModal.showModal();
});

authTabs.forEach((tab) => {
  tab.addEventListener("click", () => setAuthMode(tab.dataset.authMode));
});

authForm.addEventListener("submit", async (event) => {
  event.preventDefault();
  const form = new FormData(authForm);
  const username = String(form.get("username") || "").trim();
  const password = String(form.get("password") || "").trim();
  const nickname = String(form.get("nickname") || "").trim();
  const email = String(form.get("email") || "").trim();
  if (!username || !password) return;

  try {
    let user;
    let token = null;
    if (authMode === "login") {
      const result = await apiRequest("/auth/login", {
        method: "POST",
        body: JSON.stringify({ username, password }),
      });
      user = result.user;
      token = result.token;
    } else {
      user = await apiRequest("/user/register", {
        method: "POST",
        body: JSON.stringify({
          username,
          password,
          nickname: nickname || username,
          email: email || `${username}@local.dev`,
        }),
      });
    }
    currentUser.id = user.id;
    currentUser.loggedIn = true;
    currentUser.username = user.nickname || user.username;
    currentUser.role = user.username === "admin" ? "admin" : "creator";
    currentUser.token = token;
    localStorage.setItem("vibeUserId", String(user.id));
    if (token) {
      localStorage.setItem("vibeToken", token);
    } else {
      localStorage.removeItem("vibeToken");
    }
    authModal.close();
    authForm.reset();
    setAuthMode("login");
    showToast(`欢迎，${currentUser.username}`);
    await loadWorks();
  } catch (error) {
    showToast(error.message || (authMode === "login" ? "登录失败" : "注册失败"));
  }
});

document.querySelector("#themeToggle").addEventListener("click", () => {
  document.body.classList.toggle("dark");
});

document.addEventListener("keydown", (event) => {
  if (event.key === "/" && document.activeElement !== globalSearch) {
    event.preventDefault();
    globalSearch.focus();
  }
  if (event.key === "Escape") {
    workModal.close();
    authModal.close();
    authorModal.close();
  }
});

setInterval(() => {
  const countdown = document.querySelector("#countdown");
  if (!countdown || !state.tokenEvent?.endTime) return;
  const seconds = Math.max(0, Math.floor((new Date(state.tokenEvent.endTime).getTime() - Date.now()) / 1000));
  const hours = Math.floor(seconds / 3600);
  const minutes = Math.floor((seconds % 3600) / 60);
  countdown.innerHTML = `
    <span><strong>${String(hours).padStart(2, "0")}</strong>时</span>
    <span><strong>${String(minutes).padStart(2, "0")}</strong>分</span>
    <span><strong>${String(seconds % 60).padStart(2, "0")}</strong>秒</span>
  `;
}, 1000);

loadSavedUser().finally(async () => {
  await loadWorks();
  loadHotWorks();
  loadRecommend();
});
