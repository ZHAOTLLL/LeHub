(() => {
  const CLIENT_ID = "map_viewer_v4";
  const TEST_CLIENT = "map_sandbox_v2";
  const CELL = 8;
  const AVATAR_IMG_ALPHA = 0.68;

  const state = {
    testReq: 9100000,
    lordsList: [],
    layout: { cols: 0, rows: 0, gridW: 0, gridH: 0 },
    selection: null,
    ownerCache: new Map(),
    lastCellInfo: [],
    lordAvatarOverrides: { byName: {}, byId: {} },
    avatarOverridesFetched: false,
    avatarImgByLordId: new Map(),
    lastLordIdsSig: "",
    opHistory: [],
    detailProfileId: "",
  };

  const ui = {
    mapStatus: document.getElementById("mapStatus"),
    noWorldHint: document.getElementById("noWorldHint"),
    canvas: document.getElementById("worldCanvas"),
    canvasMeta: document.getElementById("canvasMeta"),
    canvasHint: document.getElementById("canvasHint"),
    mapLegend: document.getElementById("mapLegend"),
    testOut: document.getElementById("testOut"),
    overviewLords: document.getElementById("overviewLords"),
    overviewCells: document.getElementById("overviewCells"),
    overviewColored: document.getElementById("overviewColored"),
    overviewSelection: document.getElementById("overviewSelection"),
    sumSilver: document.getElementById("sumSilver"),
    resourceBarExtra: document.getElementById("resourceBarExtra"),
    detailHint: document.getElementById("detailHint"),
    detailBody: document.getElementById("detailBody"),
    detailTitle: document.getElementById("detailTitle"),
    detailAvatar: document.getElementById("detailAvatar"),
    detailBio: document.getElementById("detailBio"),
    selectionBadge: document.getElementById("selectionBadge"),
    quickCellKey: document.getElementById("quickCellKey"),
    quickOwnerText: document.getElementById("quickOwnerText"),
    opTimeline: document.getElementById("opTimeline"),
    chkGrid: document.getElementById("chkGrid"),
    chkBorder: document.getElementById("chkBorder"),
    testAction: document.getElementById("testAction"),
    blockGedi: document.getElementById("blockGedi"),
    blockPeikuan: document.getElementById("blockPeikuan"),
    gediTargetLord: document.getElementById("gediTargetLord"),
    peikuanLord: document.getElementById("peikuanLord"),
    peikuanDelta: document.getElementById("peikuanDelta"),
    btnRefreshAll: document.getElementById("btnRefreshAll"),
    btnInitWorld: document.getElementById("btnInitWorld"),
    btnForceInitWorld: document.getElementById("btnForceInitWorld"),
    btnFillSelection: document.getElementById("btnFillSelection"),
    btnTestRun: document.getElementById("btnTestRun"),
    btnTransferSelected: document.getElementById("btnTransferSelected"),
    btnTransferToGeo: document.getElementById("btnTransferToGeo"),
    btnFine100k: document.getElementById("btnFine100k"),
    btnReward100k: document.getElementById("btnReward100k"),
  };

  function setStatus(text) {
    ui.mapStatus.textContent = text;
  }

  function setTestOut(value) {
    ui.testOut.textContent = value;
  }

  function pushOpLog(title, detail, kind) {
    state.opHistory.unshift({
      title,
      detail,
      kind: kind || "info",
      time: new Date().toLocaleTimeString(),
    });
    state.opHistory = state.opHistory.slice(0, 8);
    renderOpTimeline();
  }

  function renderOpTimeline() {
    ui.opTimeline.innerHTML = "";
    if (!state.opHistory.length) {
      const p = document.createElement("p");
      p.className = "hint";
      p.textContent = "尚无操作。";
      ui.opTimeline.appendChild(p);
      return;
    }
    for (const item of state.opHistory) {
      const article = document.createElement("article");
      article.className = "map-op-item map-op-item--" + item.kind;
      const head = document.createElement("div");
      head.className = "map-op-head";
      const title = document.createElement("strong");
      title.textContent = item.title;
      const time = document.createElement("span");
      time.textContent = item.time;
      head.append(title, time);
      const body = document.createElement("p");
      body.textContent = item.detail;
      article.append(head, body);
      ui.opTimeline.appendChild(article);
    }
  }

  function hashString(input) {
    let h = 2166136261 >>> 0;
    for (let i = 0; i < input.length; i++) {
      h = Math.imul(h ^ input.charCodeAt(i), 16777619);
    }
    return h >>> 0;
  }

  function makePixelAvatarDataUrl(seedText) {
    const seed = hashString(seedText || "default");
    const bg = ["#2d1f17", "#24303c", "#2b243f", "#253424"][seed % 4];
    const skin = ["#f0c7a1", "#d9a87c", "#bd8d62", "#8f5f40"][(seed >>> 3) % 4];
    const armor = ["#d4af37", "#8fb6d9", "#7ec28b", "#c78484"][(seed >>> 5) % 4];
    const accent = ["#6b2f2f", "#2d5878", "#355d44", "#7f5b24"][(seed >>> 7) % 4];
    const eye = "#111";
    const pixels = [];
    function add(x, y, color, w = 1, h = 1) {
      pixels.push(`<rect x="${x}" y="${y}" width="${w}" height="${h}" fill="${color}"/>`);
    }
    add(0, 0, bg, 12, 12);
    add(3, 1, accent, 6, 2);
    add(2, 3, skin, 8, 4);
    add(4, 4, eye);
    add(7, 4, eye);
    add(3, 7, armor, 6, 3);
    add(2, 9, accent, 8, 2);
    add(3, 10, "#efe2bd", 2, 1);
    add(7, 10, "#efe2bd", 2, 1);
    const svg =
      `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 12 12" shape-rendering="crispEdges">` +
      pixels.join("") +
      `</svg>`;
    return "data:image/svg+xml;charset=UTF-8," + encodeURIComponent(svg);
  }

  function loadImage(url) {
    return new Promise((resolve, reject) => {
      const img = new Image();
      img.decoding = "async";
      img.onload = () => resolve(img);
      img.onerror = () => reject(new Error("image_load_failed"));
      img.src = url;
    });
  }

  function parseField(value, key) {
    if (!value) return "";
    const match = value.match(new RegExp("(?:^|;)" + key.replace(/[.*+?^${}()|[\]\\]/g, "\\$&") + "=([^;]*)"));
    return match ? match[1].trim() : "";
  }

  function parseOwnerFromTerritoryValue(value) {
    return parseField(value, "owner") || null;
  }

  function parseLordFromTerritoryValue(value) {
    return parseField(value, "lord") || null;
  }

  function lordIdForApi(lord) {
    if (!lord || lord.id == null || lord.id === "") return "";
    return String(lord.id).trim();
  }

  function regionLordId(region) {
    return region && region.startsWith("R-") ? region.slice(2) : region;
  }

  function hueForLord(id) {
    let h = 0;
    for (let i = 0; i < id.length; i++) h = (h * 31 + id.charCodeAt(i)) >>> 0;
    return 200 + (h % 120);
  }

  function hslForOwner(ownerId) {
    return `hsl(${hueForLord(ownerId || "?")} 55% 38%)`;
  }

  function cellKey(region, r, c) {
    return "territory/" + region + "/C" + r + "_" + c;
  }

  function lordGridDims(count) {
    const cols = Math.ceil(Math.sqrt(count));
    const rows = Math.ceil(count / cols);
    return { cols, rows };
  }

  async function apiGet(key) {
    const q = new URLSearchParams({ key, client_id: CLIENT_ID });
    const res = await fetch("/api/get?" + q.toString());
    const text = await res.text();
    try {
      return JSON.parse(text);
    } catch (_) {
      return { ok: false, err: text };
    }
  }

  async function apiMGet(keys) {
    const res = await fetch("/api/mget?client_id=" + encodeURIComponent(CLIENT_ID), {
      method: "POST",
      headers: { "Content-Type": "application/json; charset=utf-8" },
      body: JSON.stringify(keys),
    });
    const text = await res.text();
    try {
      return JSON.parse(text);
    } catch (_) {
      return { ok: false, err: text, items: [] };
    }
  }

  async function apiPutAppend(key, value, op) {
    state.testReq += 1;
    const body = new URLSearchParams({
      key,
      value,
      op,
      client_id: TEST_CLIENT,
      request_id: String(state.testReq),
    });
    const res = await fetch("/api/putappend", {
      method: "POST",
      headers: { "Content-Type": "application/x-www-form-urlencoded" },
      body,
    });
    const text = await res.text();
    try {
      return JSON.parse(text);
    } catch (_) {
      return { ok: false, err: text };
    }
  }

  async function loadAvatarOverridesOnce() {
    if (state.avatarOverridesFetched) return;
    try {
      const res = await fetch("./lord_avatar_urls.json", { cache: "no-store" });
      if (res.ok) {
        const json = await res.json();
        if (json && typeof json.byName === "object" && json.byName) state.lordAvatarOverrides.byName = json.byName;
        if (json && typeof json.byId === "object" && json.byId) state.lordAvatarOverrides.byId = json.byId;
      }
    } catch (_) {}
    state.avatarOverridesFetched = true;
  }

  function defaultAvatarUrl(lord) {
    return makePixelAvatarDataUrl(((lord && lord.name) || "") + "|" + lordIdForApi(lord));
  }

  function resolveAvatarUrl(lord) {
    const id = lordIdForApi(lord);
    const name = (lord && lord.name ? lord.name : "").trim();
    if (id && state.lordAvatarOverrides.byId[id]) return state.lordAvatarOverrides.byId[id];
    if (name && state.lordAvatarOverrides.byName[name]) return state.lordAvatarOverrides.byName[name];
    return defaultAvatarUrl(lord);
  }

  async function preloadLordAvatars() {
    await loadAvatarOverridesOnce();
    const pending = [];
    for (const lord of state.lordsList) {
      const id = lordIdForApi(lord);
      if (state.avatarImgByLordId.has(id)) continue;
      const url = resolveAvatarUrl(lord);
      pending.push(
        loadImage(url).then(
          (img) => state.avatarImgByLordId.set(id, img),
          () => state.avatarImgByLordId.set(id, null),
        ),
      );
    }
    await Promise.all(pending);
  }

  function drawImageCoverInCircle(ctx, img, cx, cy, r) {
    ctx.save();
    ctx.beginPath();
    ctx.arc(cx, cy, r, 0, Math.PI * 2);
    ctx.closePath();
    ctx.clip();
    if (img && img.complete && img.naturalWidth > 0) {
      ctx.globalAlpha = AVATAR_IMG_ALPHA;
      const scale = (2 * r) / Math.min(img.naturalWidth, img.naturalHeight);
      const dw = img.naturalWidth * scale;
      const dh = img.naturalHeight * scale;
      ctx.drawImage(img, cx - dw / 2, cy - dh / 2, dw, dh);
    } else {
      ctx.fillStyle = "rgba(35, 30, 24, 0.55)";
      ctx.fillRect(cx - r, cy - r, 2 * r, 2 * r);
    }
    ctx.restore();
    ctx.beginPath();
    ctx.arc(cx, cy, r, 0, Math.PI * 2);
    ctx.strokeStyle = "rgba(212, 175, 55, 0.82)";
    ctx.lineWidth = Math.max(1.2, r / 16);
    ctx.stroke();
  }

  function drawLordLabelFallback(ctx, cx, cy, lord, r) {
    const fs = Math.max(9, Math.min(13, Math.floor(r * 0.85)));
    let text = ((lord && lord.name) || lordIdForApi(lord) || "").trim();
    if (!text) text = "?";
    if (text.length > 4) text = text.slice(0, 3) + "…";
    ctx.save();
    ctx.font = `600 ${fs}px "Noto Serif SC", "Source Han Serif SC", SimSun, serif`;
    ctx.textAlign = "center";
    ctx.textBaseline = "middle";
    ctx.lineWidth = Math.max(2, Math.floor(fs / 5));
    ctx.strokeStyle = "rgba(8, 6, 4, 0.88)";
    ctx.fillStyle = "rgba(244, 228, 176, 0.96)";
    ctx.strokeText(text, cx, cy);
    ctx.fillText(text, cx, cy);
    ctx.restore();
  }

  function fillLordSelects() {
    ui.gediTargetLord.innerHTML = "";
    ui.peikuanLord.innerHTML = "";
    for (const lord of state.lordsList) {
      const label = `${lord.name || lordIdForApi(lord)} (${lordIdForApi(lord)})`;
      const gOption = document.createElement("option");
      gOption.value = lordIdForApi(lord);
      gOption.textContent = label;
      ui.gediTargetLord.appendChild(gOption);
      const pOption = document.createElement("option");
      pOption.value = lordIdForApi(lord);
      pOption.textContent = label;
      ui.peikuanLord.appendChild(pOption);
    }
  }

  function updateOverview() {
    const cells = state.lastCellInfo.filter((info) => !info.empty).length;
    ui.overviewLords.textContent = String(state.lordsList.length || "—");
    ui.overviewCells.textContent = cells ? String(cells) : "—";
    ui.overviewColored.textContent = String(state.ownerCache.size || 0);
    ui.overviewSelection.textContent = state.selection ? `${state.selection.region} · (${state.selection.r},${state.selection.c})` : "未选中";
  }

  function buildLegendChips() {
    ui.mapLegend.innerHTML = "";
    const counts = new Map();
    for (const [, owner] of state.ownerCache) {
      const key = owner || "?";
      counts.set(key, (counts.get(key) || 0) + 1);
    }
    const ids = Array.from(counts.keys()).sort();
    for (const id of ids) {
      const chip = document.createElement("span");
      chip.className = "map-legend-chip";
      const dot = document.createElement("i");
      dot.style.background = hslForOwner(id);
      const lord = state.lordsList.find((item) => lordIdForApi(item) === id);
      const label = lord ? lord.name || id : id;
      chip.append(dot, document.createTextNode(`${label} · ${counts.get(id) || 0} 城`));
      ui.mapLegend.appendChild(chip);
    }
  }

  function renderCanvas() {
    if (!state.lordsList.length || !state.lastCellInfo.length) return;
    const ctx = ui.canvas.getContext("2d");
    const gw = state.layout.gridW;
    const gh = state.layout.gridH;
    const showGrid = ui.chkGrid.checked;
    const showBorder = ui.chkBorder.checked;

    ctx.fillStyle = "#0d1520";
    ctx.fillRect(0, 0, ui.canvas.width, ui.canvas.height);

    let idx = 0;
    for (let gy = 0; gy < gh; gy++) {
      for (let gx = 0; gx < gw; gx++) {
        const info = state.lastCellInfo[idx++];
        const x = gx * CELL;
        const y = gy * CELL;
        if (info.empty) {
          ctx.fillStyle = "#0a121c";
          ctx.fillRect(x, y, CELL, CELL);
          continue;
        }
        const owner = state.ownerCache.get(info.key) || regionLordId(info.region);
        ctx.fillStyle = hslForOwner(owner);
        ctx.fillRect(x, y, CELL, CELL);
      }
    }

    if (showBorder) {
      ctx.strokeStyle = "rgba(212, 175, 55, 0.35)";
      ctx.lineWidth = 1;
      for (let lr = 0; lr < state.layout.rows; lr++) {
        for (let lc = 0; lc < state.layout.cols; lc++) {
          const x = lc * 6 * CELL;
          const y = lr * 6 * CELL;
          ctx.strokeRect(x + 0.5, y + 0.5, 6 * CELL - 1, 6 * CELL - 1);
        }
      }
    }

    if (showGrid) {
      ctx.strokeStyle = "rgba(0, 0, 0, 0.22)";
      ctx.lineWidth = 1;
      for (let gx = 0; gx <= gw; gx++) {
        ctx.beginPath();
        ctx.moveTo(gx * CELL + 0.5, 0);
        ctx.lineTo(gx * CELL + 0.5, gh * CELL);
        ctx.stroke();
      }
      for (let gy = 0; gy <= gh; gy++) {
        ctx.beginPath();
        ctx.moveTo(0, gy * CELL + 0.5);
        ctx.lineTo(gw * CELL, gy * CELL + 0.5);
        ctx.stroke();
      }
    }

    const blockPx = 6 * CELL;
    const radius = Math.min(blockPx * 0.26, CELL * 1.85, 19);
    for (let lr = 0; lr < state.layout.rows; lr++) {
      for (let lc = 0; lc < state.layout.cols; lc++) {
        const lordIndex = lr * state.layout.cols + lc;
        if (lordIndex >= state.lordsList.length) continue;
        const lord = state.lordsList[lordIndex];
        const cx = lc * blockPx + blockPx / 2;
        const cy = lr * blockPx + blockPx / 2;
        const img = state.avatarImgByLordId.get(lordIdForApi(lord));
        if (img && img.complete && img.naturalWidth > 0) {
          drawImageCoverInCircle(ctx, img, cx, cy, radius);
        } else {
          ctx.save();
          ctx.beginPath();
          ctx.arc(cx, cy, radius, 0, Math.PI * 2);
          ctx.fillStyle = "rgba(28, 24, 18, 0.58)";
          ctx.fill();
          ctx.restore();
          drawLordLabelFallback(ctx, cx, cy, lord, radius * 0.48);
        }
      }
    }

    if (state.selection) {
      ctx.strokeStyle = "rgba(255, 220, 120, 0.95)";
      ctx.lineWidth = 2;
      ctx.strokeRect(state.selection.gx * CELL + 1, state.selection.gy * CELL + 1, CELL - 2, CELL - 2);
    }

    ui.canvasMeta.textContent = `${gw}×${gh} 格 · ${state.lordsList.length} 名领主 · 每格 ${CELL}px`;
    ui.canvasHint.textContent = `共 ${state.ownerCache.size} 座城已缓存；点击地图即可在右栏查看州郡军报与快捷处置。`;
    updateOverview();
  }

  async function fetchOwnersBatch(keys, opts) {
    const into = opts && opts.into instanceof Map ? opts.into : new Map();
    const onProgress = opts && typeof opts.onProgress === "function" ? opts.onProgress : null;
    const afterChunk = opts && typeof opts.afterChunk === "function" ? opts.afterChunk : null;
    const chunkSize = (opts && opts.chunkSize) || 8192;
    let done = 0;
    if (onProgress) onProgress(0, keys.length);
    for (let i = 0; i < keys.length; i += chunkSize) {
      const part = keys.slice(i, i + chunkSize);
      const data = await apiMGet(part);
      if (!data.ok || !Array.isArray(data.items)) break;
      for (const item of data.items) {
        let owner = null;
        if (item.ok && item.err === "OK" && item.value) owner = parseOwnerFromTerritoryValue(item.value);
        into.set(item.key, owner);
      }
      done += part.length;
      if (onProgress) onProgress(Math.min(done, keys.length), keys.length);
      if (afterChunk) afterChunk(into);
    }
    return into;
  }

  async function refreshResourceBar() {
    if (!state.lordsList.length) return;
    const lords = state.lordsList.slice(0, 12);
    const keys = lords.map((lord) => "player/" + lordIdForApi(lord) + "/resource");
    const data = await apiMGet(keys);
    let sum = 0;
    const parts = [];
    if (data.ok && Array.isArray(data.items)) {
      for (const item of data.items) {
        let value = 0;
        if (item.ok && item.err === "OK" && item.value !== "") {
          value = parseInt(String(item.value), 10) || 0;
        }
        sum += value;
        const playerId = item.key.split("/")[1] || "?";
        parts.push(`${playerId}:${(value / 10000).toFixed(0)}万`);
      }
    }
    ui.sumSilver.textContent = `${(sum / 10000).toFixed(0)}万两（前12领主合计）`;
    ui.resourceBarExtra.textContent = parts.join(" · ");
  }

  function hitTestCanvas(ev) {
    const rect = ui.canvas.getBoundingClientRect();
    const scaleX = ui.canvas.width / rect.width;
    const scaleY = ui.canvas.height / rect.height;
    const gx = Math.floor(((ev.clientX - rect.left) * scaleX) / CELL);
    const gy = Math.floor(((ev.clientY - rect.top) * scaleY) / CELL);
    if (gx < 0 || gy < 0 || gx >= state.layout.gridW || gy >= state.layout.gridH) return null;
    const lordCol = Math.floor(gx / 6);
    const lordRow = Math.floor(gy / 6);
    const lordIndex = lordRow * state.layout.cols + lordCol;
    if (lordIndex >= state.lordsList.length) return null;
    const lord = state.lordsList[lordIndex];
    const r = gy % 6;
    const c = gx % 6;
    const region = lord.region || "R-" + lordIdForApi(lord);
    return { gx, gy, r, c, lordIndex, region, lordId: lordIdForApi(lord), key: cellKey(region, r, c) };
  }

  function syncSelectionSummary(owner, selection) {
    ui.selectionBadge.textContent = selection ? `${selection.region} · ${selection.r},${selection.c}` : "未选中";
    ui.quickCellKey.textContent = selection ? selection.key : "未选中";
    ui.quickOwnerText.textContent = owner || "—";
    updateOverview();
  }

  async function loadCellDetail(selection) {
    ui.detailHint.style.display = "none";
    ui.detailBody.style.display = "block";
    document.getElementById("d-cell-key").textContent = selection.key;
    document.getElementById("d-tid").textContent = selection.region;
    document.getElementById("d-rc").textContent = `${selection.r}, ${selection.c}`;

    const geoLord = state.lordsList[selection.lordIndex];
    const geoId = lordIdForApi(geoLord);
    const territoryJson = await apiGet(selection.key);
    let owner = null;
    let regLord = null;
    let raw = "";
    if (territoryJson.ok && territoryJson.err === "OK" && territoryJson.value) {
      raw = territoryJson.value;
      owner = parseOwnerFromTerritoryValue(territoryJson.value);
      regLord = parseLordFromTerritoryValue(territoryJson.value);
    }

    const profileId = owner || regLord || geoId;
    state.detailProfileId = profileId;
    const meta = state.lordsList.find((lord) => lordIdForApi(lord) === profileId) || geoLord;
    const profileJson = await apiGet("player/" + profileId + "/profile");
    let profileName = (meta && meta.name) || profileId;
    let bio = (meta && meta.bio) || "";
    if (profileJson.ok && profileJson.err === "OK" && profileJson.value) {
      profileName = parseField(profileJson.value, "name") || profileName;
      bio = parseField(profileJson.value, "bio") || bio;
    }

    const resourceJson = await apiGet("player/" + profileId + "/resource");
    const resourceText = resourceJson.ok && resourceJson.err === "OK" ? resourceJson.value || "0" : resourceJson.err || "—";

    ui.detailTitle.textContent = `${profileName} · 城 (${selection.r},${selection.c})`;
    document.getElementById("d-name").textContent = profileName;
    document.getElementById("d-lord").textContent = regLord || owner || geoId;
    document.getElementById("d-owner").textContent = owner || "—";
    document.getElementById("d-res").textContent = resourceText;
    document.getElementById("d-raw").textContent = raw || "—";
    ui.detailBio.textContent = bio || "暂无人物传记。";
    ui.detailAvatar.src = resolveAvatarUrl(meta);
    ui.detailAvatar.alt = `${profileName} 头像`;
    ui.gediTargetLord.value = owner || geoId;
    ui.peikuanLord.value = profileId;
    syncSelectionSummary(owner || geoId, selection);
  }

  async function runTransfer(newOwner, sourceLabel) {
    if (!state.selection) {
      setTestOut("请先点击地图选中要割让的城池格");
      return;
    }
    const value = `owner=${newOwner};lord=${newOwner};r=${state.selection.r};c=${state.selection.c}`;
    const result = await apiPutAppend(state.selection.key, value, "Put");
    setTestOut(JSON.stringify(result, null, 2));
    if (result.ok && result.err === "OK") {
      state.ownerCache.set(state.selection.key, newOwner);
      buildLegendChips();
      renderCanvas();
      await loadCellDetail(state.selection);
      await refreshResourceBar();
      pushOpLog("割地成功", `${sourceLabel} -> ${newOwner}，${state.selection.key}`, "success");
      setStatus(`已完成割地：${state.selection.key} -> ${newOwner}`);
      return;
    }
    pushOpLog("割地失败", result.err || "未知错误", "danger");
  }

  async function runResourceAdjust(delta, sourceLabel) {
    const playerId = ui.peikuanLord.value;
    const key = "player/" + playerId + "/resource";
    const current = await apiGet(key);
    let base = 0;
    if (current.ok && current.err === "OK" && current.value) {
      base = parseInt(String(current.value), 10) || 0;
    }
    const nextValue = String(base + delta);
    const result = await apiPutAppend(key, nextValue, "Put");
    setTestOut(JSON.stringify({ base, delta, nextValue, resp: result }, null, 2));
    if (result.ok && result.err === "OK") {
      await refreshResourceBar();
      if (state.selection) await loadCellDetail(state.selection);
      pushOpLog("赔款/赏银成功", `${sourceLabel} ${playerId} ${delta > 0 ? "+" : ""}${delta}`, "success");
      setStatus(`已更新 ${playerId} 白银：${delta > 0 ? "+" : ""}${delta}`);
      return;
    }
    pushOpLog("赔款/赏银失败", result.err || "未知错误", "danger");
  }

  async function paintWorld(refetch) {
    if (!state.lordsList.length) {
      ui.canvasHint.textContent = "无世界数据";
      updateOverview();
      return;
    }

    const dims = lordGridDims(state.lordsList.length);
    state.layout = { cols: dims.cols, rows: dims.rows, gridW: dims.cols * 6, gridH: dims.rows * 6 };
    ui.canvas.width = state.layout.gridW * CELL;
    ui.canvas.height = state.layout.gridH * CELL;

    const keys = [];
    const cellInfo = [];
    for (let gy = 0; gy < state.layout.gridH; gy++) {
      for (let gx = 0; gx < state.layout.gridW; gx++) {
        const lordCol = Math.floor(gx / 6);
        const lordRow = Math.floor(gy / 6);
        const lordIndex = lordRow * state.layout.cols + lordCol;
        const r = gy % 6;
        const c = gx % 6;
        if (lordIndex >= state.lordsList.length) {
          cellInfo.push({ empty: true });
          continue;
        }
        const lord = state.lordsList[lordIndex];
        const region = lord.region || "R-" + lordIdForApi(lord);
        const key = cellKey(region, r, c);
        keys.push(key);
        cellInfo.push({ empty: false, lordIndex, region, r, c, key });
      }
    }
    state.lastCellInfo = cellInfo;

    const idsSig = state.lordsList.map((lord) => `${lordIdForApi(lord)}:${lord.name || ""}`).join(",");
    if (idsSig !== state.lastLordIdsSig) {
      state.avatarImgByLordId.clear();
      state.lastLordIdsSig = idsSig;
    }

    if (refetch !== false) {
      state.ownerCache = new Map();
      await fetchOwnersBatch(keys, {
        into: state.ownerCache,
        chunkSize: 8192,
        onProgress: (current, total) => setStatus(`着色进度 ${current}/${total}`),
        afterChunk: () => {
          buildLegendChips();
          renderCanvas();
        },
      });
      buildLegendChips();
      await refreshResourceBar();
      setStatus("已完成全图着色");
    }

    setStatus((ui.mapStatus.textContent ? ui.mapStatus.textContent + " · " : "") + "加载像素头像…");
    await preloadLordAvatars();
    setStatus("沙盘就绪");
    renderCanvas();
  }

  async function bootstrap() {
    const json = await apiGet("meta/lords_json");
    if (json.ok && json.err === "OK" && json.value) {
      ui.noWorldHint.style.display = "none";
      try {
        state.lordsList = JSON.parse(json.value);
        fillLordSelects();
        pushOpLog("世界载入", `共 ${state.lordsList.length} 名领主`, "info");
      } catch (error) {
        state.lordsList = [];
        ui.noWorldHint.style.display = "block";
        ui.noWorldHint.textContent = "meta/lords_json 解析失败: " + error;
      }
      return;
    }
    state.lordsList = [];
    ui.noWorldHint.style.display = "block";
  }

  function wireEvents() {
    ui.canvas.addEventListener("click", async (ev) => {
      const selection = hitTestCanvas(ev);
      if (!selection) return;
      state.selection = selection;
      await loadCellDetail(selection);
      renderCanvas();
      pushOpLog("选中城池", `${selection.key}`, "info");
    });

    ui.chkGrid.addEventListener("change", renderCanvas);
    ui.chkBorder.addEventListener("change", renderCanvas);

    ui.testAction.addEventListener("change", () => {
      const action = ui.testAction.value;
      ui.blockGedi.style.display = action === "gedi" ? "block" : "none";
      ui.blockPeikuan.style.display = action === "peikuan" ? "block" : "none";
    });

    ui.btnFillSelection.addEventListener("click", () => {
      if (!state.selection) {
        setTestOut("请先在地图上选中一格");
        return;
      }
      ui.gediTargetLord.value = state.selection.lordId;
      setTestOut("已绑定当前选中格：" + state.selection.key);
    });

    ui.btnTransferSelected.addEventListener("click", () => runTransfer(ui.gediTargetLord.value, "手动割地"));
    ui.btnTransferToGeo.addEventListener("click", () => {
      if (!state.selection) {
        setTestOut("请先在地图上选中一格");
        return;
      }
      runTransfer(state.selection.lordId, "恢复州域登记领主");
    });
    ui.btnFine100k.addEventListener("click", () => {
      ui.peikuanDelta.value = "-100000";
      runResourceAdjust(-100000, "罚银");
    });
    ui.btnReward100k.addEventListener("click", () => {
      ui.peikuanDelta.value = "100000";
      runResourceAdjust(100000, "赏银");
    });

    ui.btnTestRun.addEventListener("click", async () => {
      try {
        if (ui.testAction.value === "query") {
          if (!state.selection) {
            setTestOut("请先点击地图选中城池");
            return;
          }
          await loadCellDetail(state.selection);
          setTestOut("已刷新右侧军报");
          pushOpLog("刷新军报", state.selection.key, "info");
          return;
        }
        if (ui.testAction.value === "gedi") {
          await runTransfer(ui.gediTargetLord.value, "面板割地");
          return;
        }
        if (ui.testAction.value === "peikuan") {
          const delta = parseInt(ui.peikuanDelta.value, 10) || 0;
          await runResourceAdjust(delta, "面板赔款");
        }
      } catch (error) {
        setTestOut(String(error));
        pushOpLog("操作异常", String(error), "danger");
      }
    });

    ui.btnRefreshAll.addEventListener("click", async () => {
      setStatus("请求刷新全图…");
      await paintWorld(true);
      pushOpLog("刷新沙盘", "全图着色与资源条已刷新", "info");
    });

    ui.btnInitWorld.addEventListener("click", async () => {
      setStatus("请求初始化…");
      try {
        const res = await fetch("/api/init_world?" + new URLSearchParams({ seed: String(Date.now()) }));
        const text = await res.text();
        setStatus(text.slice(0, 180));
        pushOpLog("初始化世界", text.slice(0, 120), "info");
        await bootstrap();
        state.selection = null;
        await paintWorld(true);
      } catch (error) {
        setStatus("失败: " + error);
        pushOpLog("初始化失败", String(error), "danger");
      }
    });

    ui.btnForceInitWorld.addEventListener("click", async () => {
      if (
        !window.confirm(
          "将强制重新写入整张沙盘（覆盖账本中已有世界），并对各节点落盘 KV 快照，再把 snapshotPersist0.txt 复制为 config/world_init_snapshot.txt。\n\n请确认 Raft 与 HTTP 桥的工作目录为项目根目录且节点 0 可写快照。耗时较长，是否继续？",
        )
      ) {
        return;
      }
      setStatus("强制初始化并更新仓库快照…");
      try {
        const res = await fetch(
          "/api/init_world?" +
            new URLSearchParams({
              seed: String(Date.now()),
              force: "1",
              update_bundled_snapshot: "1",
            }),
        );
        const text = await res.text();
        setStatus(text.slice(0, 260));
        pushOpLog("强制初始化", text.slice(0, 140), "warning");
        await bootstrap();
        state.selection = null;
        await paintWorld(true);
      } catch (error) {
        setStatus("失败: " + error);
        pushOpLog("强制初始化失败", String(error), "danger");
      }
    });
  }

  wireEvents();
  renderOpTimeline();
  bootstrap().then(() => paintWorld(true));
})();
