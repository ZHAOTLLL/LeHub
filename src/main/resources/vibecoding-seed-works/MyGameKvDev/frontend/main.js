const logArea = document.getElementById("logArea");
const btnBattle = document.getElementById("btnBattle");
const btnGov = document.getElementById("btnGov");
const btnShuffle = document.getElementById("btnShuffle");
const btnClear = document.getElementById("btnClear");
const btnDefect = document.getElementById("btnDefect");
const mapStats = document.getElementById("mapStats");
const worldMap = document.getElementById("worldMap");
const fromLord = document.getElementById("fromLord");
const toLord = document.getElementById("toLord");
const playerIdInput = document.getElementById("playerIdInput");
const ctx = worldMap.getContext("2d");

const MAP_SIZE = 512;
const BLOCK_SIZE = 32;
const GRID_COUNT = MAP_SIZE / BLOCK_SIZE; // 16
const TOTAL_BLOCKS = GRID_COUNT * GRID_COUNT; // 256
const KING_COUNT = 5;

const palette = [
  "#4cc9f0",
  "#f72585",
  "#b5179e",
  "#7209b7",
  "#3a0ca3",
  "#4361ee",
  "#4895ef",
  "#43aa8b",
  "#f9c74f",
  "#f9844a",
  "#90be6d",
  "#f94144",
];

let owners = [];

function recommendedKings(totalBlocks) {
  // 以每位国王管理约 45~55 个地块为目标，兼顾演示可读性与集群规模。
  const targetPerKing = 50;
  let kings = Math.ceil(totalBlocks / targetPerKing);
  if (kings < 3) kings = 3;
  // Raft 节点建议奇数，便于多数派判定。
  if (kings % 2 === 0) kings += 1;
  return kings;
}

function initMapOwners() {
  owners = [];
  for (let i = 0; i < TOTAL_BLOCKS; i += 1) {
    owners.push((i % KING_COUNT) + 1); // 每个玩家地块归属到某个领主
  }
}

function shuffleOwners() {
  for (let i = owners.length - 1; i > 0; i -= 1) {
    const j = Math.floor(Math.random() * (i + 1));
    [owners[i], owners[j]] = [owners[j], owners[i]];
  }
}

function drawMap() {
  ctx.clearRect(0, 0, MAP_SIZE, MAP_SIZE);
  for (let y = 0; y < GRID_COUNT; y += 1) {
    for (let x = 0; x < GRID_COUNT; x += 1) {
      const idx = y * GRID_COUNT + x;
      const owner = owners[idx];
      const color = palette[(owner - 1) % palette.length];
      ctx.fillStyle = color;
      ctx.fillRect(x * BLOCK_SIZE, y * BLOCK_SIZE, BLOCK_SIZE, BLOCK_SIZE);
      ctx.strokeStyle = "#0b1220";
      ctx.lineWidth = 1;
      ctx.strokeRect(x * BLOCK_SIZE, y * BLOCK_SIZE, BLOCK_SIZE, BLOCK_SIZE);
    }
  }
}

function renderStats() {
  const kings = KING_COUNT;
  const territoryCountByLord = Array.from({ length: KING_COUNT }, () => 0);
  owners.forEach((lordId) => {
    territoryCountByLord[lordId - 1] += 1;
  });
  const detail = territoryCountByLord.map((count, idx) => `领主${idx + 1}: ${count} 块`).join(" | ");
  mapStats.innerHTML = [
    `地图尺寸：<b>${MAP_SIZE}x${MAP_SIZE}</b>`,
    `地块尺寸：<b>${BLOCK_SIZE}x${BLOCK_SIZE}</b>`,
    `地块数量：<b>${TOTAL_BLOCKS}</b>（${GRID_COUNT}x${GRID_COUNT}）`,
    `初始玩家容量：<b>${TOTAL_BLOCKS}</b>（每玩家 1 块）`,
    `建议国王节点数：<b>${kings}</b>（Raft 奇数节点，当前规模推荐）`,
    `当前领主地块分布：<b>${detail}</b>`,
  ].join("<br/>");
}

function initDefectControls() {
  fromLord.innerHTML = "";
  toLord.innerHTML = "";
  for (let i = 1; i <= KING_COUNT; i += 1) {
    const optionA = document.createElement("option");
    optionA.value = String(i);
    optionA.textContent = `领主${i}`;
    const optionB = optionA.cloneNode(true);
    fromLord.appendChild(optionA);
    toLord.appendChild(optionB);
  }
  fromLord.value = "1";
  toLord.value = "2";
}

function appendLog(text) {
  const time = new Date().toLocaleTimeString();
  logArea.textContent += `\n[${time}] ${text}`;
}

btnBattle.addEventListener("click", () => {
  appendLog("模拟战斗流程开始：下战书 -> 见证加入 -> 激活 -> 打扫战场");
  appendLog("（占位）后续可在这里调用业务层 HTTP 接口。");
});

btnGov.addEventListener("click", () => {
  appendLog("模拟治理流程开始：请天子退位 -> 廷议投票 -> 颁布诏书");
  appendLog("（占位）后续可在这里调用权力层/账本层接口。");
});

btnShuffle.addEventListener("click", () => {
  shuffleOwners();
  drawMap();
  renderStats();
  appendLog("已重新分配 256 个 32x32 领地块。");
});

btnDefect.addEventListener("click", () => {
  const fromId = Number(fromLord.value);
  const toId = Number(toLord.value);
  if (Number.isNaN(fromId) || Number.isNaN(toId) || fromId === toId) {
    appendLog("投靠失败：原领主和目标领主必须不同。");
    return;
  }

  let playerIdx = -1;
  const customPlayerId = Number(playerIdInput.value);
  if (!Number.isNaN(customPlayerId) && customPlayerId > 0 && customPlayerId <= TOTAL_BLOCKS) {
    const idx = customPlayerId - 1;
    if (owners[idx] !== fromId) {
      appendLog(`投靠失败：玩家${customPlayerId} 当前不属于领主${fromId}。`);
      return;
    }
    playerIdx = idx;
  } else {
    const candidates = [];
    for (let i = 0; i < owners.length; i += 1) {
      if (owners[i] === fromId) candidates.push(i);
    }
    if (candidates.length === 0) {
      appendLog(`投靠失败：领主${fromId} 目前没有可转移玩家。`);
      return;
    }
    const randomPos = Math.floor(Math.random() * candidates.length);
    playerIdx = candidates[randomPos];
  }

  owners[playerIdx] = toId;
  drawMap();
  renderStats();
  appendLog(`玩家${playerIdx + 1} 已从领主${fromId} 投靠到领主${toId}。`);
});

btnClear.addEventListener("click", () => {
  logArea.textContent = "日志已清空。";
});

initMapOwners();
initDefectControls();
drawMap();
renderStats();
appendLog("地图初始化完成：512x512，16x16 分块。");
