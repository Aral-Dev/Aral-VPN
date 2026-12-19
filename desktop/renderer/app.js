'use strict';

/* ==========================================================================
   ARAL VPN Desktop — renderer core + ARAL screens
   Shared helpers, state, rendering for ARAL, ARAL dialogs, canvas charts and
   event binding.  FOX screens and the sign-in dialog live in app-fox.js.
   ========================================================================== */

const PUBLIC_SUB_URL = 'https://raw.githubusercontent.com/Aral-Dev/Aral-config-free/main/Free%20Config';
const RELEASE_URL = 'https://github.com/Aral-Dev/Aral-VPN/releases/latest';
const SITE_NAMES = ['Google', 'Cloudflare', 'YouTube', 'Gemini', 'Apple', 'Samsung'];
const FOX_ADS_RULE = 'geosite:category-ads-all';
const FOX_DNS_PRESETS = {
  system: [],
  auto: ['https://1.1.1.1/dns-query', 'https://8.8.8.8/dns-query', 'https://9.9.9.9/dns-query'],
  cloudflare: ['https://1.1.1.1/dns-query', 'https://1.0.0.1/dns-query'],
  google: ['https://8.8.8.8/dns-query', 'https://8.8.4.4/dns-query'],
  quad9: ['https://9.9.9.9/dns-query', 'https://149.112.112.112/dns-query'],
  cloudflare_dot: ['tls://1.1.1.1', 'tls://1.0.0.1'],
};

let state = null;
let api = window.aral;
let suppressDocClick = false;

const ui = {
  app: 'aral',
  aralTab: 0,
  foxTab: 0,
  expandedGroups: [],
  usageRange: 0,
  menu: null,
  modal: null,
  login: null,
  forms: {},
  models: {},
  foxQuery: '',
  foxSortMode: 0,
  foxConfig: null,
  foxConfigLoaded: false,
  foxConfigLoading: false,
  mtuText: '',
  dnsText: '',
  customDns: false,
  foxAutoSig: '',
  foxQuotaSig: '',
  resetScroll: false,
  logs: null,
  foxLogs: null,
};

/* ------------------------------------------------------------------ helpers */

function esc(v) {
  return String(v == null ? '' : v)
    .replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;').replace(/'/g, '&#39;');
}

function ic(name, cls = 's20') {
  const url = `icons/${name}.svg`;
  return `<span class="icon ${cls}" style="-webkit-mask-image:url('${url}');mask-image:url('${url}')" aria-hidden="true"></span>`;
}

function flagEmoji(code) {
  const c = String(code || '').trim().toUpperCase();
  if (!/^[A-Z]{2}$/.test(c)) return '';
  return String.fromCodePoint(...[...c].map((ch) => 0x1f1e6 + ch.charCodeAt(0) - 65));
}

function fmtSpeed(b) {
  if (b == null || b < 0) return '—';
  const n = Number(b);
  if (n >= 1048576) return `${(n / 1048576).toFixed(1)} MB/s`;
  if (n >= 1024) return `${Math.round(n / 1024)} KB/s`;
  return `${Math.round(n)} B/s`;
}

function fmtSize(b) {
  if (!b || b <= 0) return '0 B';
  const n = Number(b);
  if (n >= 1073741824) return `${(n / 1073741824).toFixed(2)} GB`;
  if (n >= 1048576) return `${(n / 1048576).toFixed(1)} MB`;
  if (n >= 1024) return `${Math.round(n / 1024)} KB`;
  return `${Math.round(n)} B`;
}

function foxBytes(b) {
  if (!b || b <= 0) return '0';
  const units = ['B', 'KB', 'MB', 'GB', 'TB'];
  let v = Number(b);
  let i = 0;
  while (v >= 1024 && i < units.length - 1) { v /= 1024; i++; }
  return i === 0 ? `${b} B` : `${v.toFixed(1)} ${units[i]}`;
}

function fmtDur(sec) {
  const s = Math.max(0, Math.floor(sec || 0));
  return `${String(Math.floor(s / 3600)).padStart(2, '0')}:${String(Math.floor((s % 3600) / 60)).padStart(2, '0')}:${String(s % 60).padStart(2, '0')}`;
}

function fmtPing(p) {
  if (p == null) return '—';
  if (p === -2) return '…';
  return p < 0 ? '—' : `${p} ms`;
}

function pingDotClass(p) {
  if (p == null || p < 0) return p === -2 ? 'testing' : '';
  if (p < 150) return 'green';
  if (p < 400) return 'yellow';
  return 'red';
}

function pingChipClass(p) {
  if (p == null || p < 0) return '';
  if (p < 150) return 'green';
  if (p < 400) return 'primary';
  return 'red';
}

function pingDot(p) {
  return `<span class="ping-dot ${pingDotClass(p)}"></span>`;
}

function resetDate(iso) {
  if (!iso) return '';
  const m = /^(\d{4})-(\d{2})-(\d{2})/.exec(String(iso));
  return m ? `${m[1]}/${m[2]}/${m[3]}` : String(iso).slice(0, 10);
}

function getPath(obj, path) {
  let cur = obj;
  for (const k of path) {
    if (cur == null || typeof cur !== 'object' || Array.isArray(cur)) return undefined;
    cur = cur[k];
  }
  return cur === null ? undefined : cur;
}

function strAt(obj, path, def = '') {
  const v = getPath(obj, path);
  return typeof v === 'string' && v ? v : def;
}

function boolAt(obj, path, def = false) {
  const v = getPath(obj, path);
  return typeof v === 'boolean' ? v : def;
}

function listAt(obj, path) {
  const v = getPath(obj, path);
  return Array.isArray(v) ? v.filter((x) => typeof x === 'string' && x) : [];
}

function form(name, defaults) {
  if (!ui.forms[name]) ui.forms[name] = { ...defaults };
  return ui.forms[name];
}

function modelVal(key, fallback) {
  return ui.models[key] != null ? ui.models[key] : fallback;
}

function connLabel(c) {
  return c === 'CONNECTED' ? 'متصل است' : c === 'CONNECTING' ? 'در حال اتصال…' : c === 'STOPPING' ? 'در حال قطع…' : 'متصل نیست';
}

/* --------------------------------------------------------------- usage stats */

function pad2(n) { return String(n).padStart(2, '0'); }
function dayKey(d) { return `${d.getFullYear()}-${pad2(d.getMonth() + 1)}-${pad2(d.getDate())}`; }
function parseDay(key) {
  const m = /^(\d{4})-(\d{2})-(\d{2})$/.exec(key || '');
  return m ? new Date(Number(m[1]), Number(m[2]) - 1, Number(m[3])) : null;
}
function addDays(d, n) { const x = new Date(d.getFullYear(), d.getMonth(), d.getDate()); x.setDate(x.getDate() + n); return x; }
function weekStart(d) { const x = new Date(d.getFullYear(), d.getMonth(), d.getDate()); const delta = (x.getDay() + 1) % 7; x.setDate(x.getDate() - delta); return x; }
function monthStart(d) { return new Date(d.getFullYear(), d.getMonth(), 1); }
function sameDay(a, b) { return dayKey(a) === dayKey(b); }

const WEEKDAY_SHORT = ['ی', 'د', 'س', 'چ', 'پ', 'ج', 'ش'];
function faWeekLabel(d) {
  try { return new Intl.DateTimeFormat('fa-IR', { day: 'numeric', month: 'short' }).format(d); }
  catch (_) { return `${d.getDate()}/${d.getMonth() + 1}`; }
}
function faMonthLabel(d) {
  try { return new Intl.DateTimeFormat('fa-IR', { month: 'short' }).format(d); }
  catch (_) { return `${d.getMonth() + 1}`; }
}

function usageBuckets(usage, range, today = new Date()) {
  const map = new Map();
  let daysTotal = 0;
  for (const u of usage || []) {
    const d = parseDay(u.date);
    if (d) { map.set(dayKey(d), u); daysTotal += (u.up || 0) + (u.down || 0); }
  }
  const sumRange = (from, to) => {
    let up = 0, down = 0;
    for (const [k, v] of map) {
      const d = parseDay(k);
      if (d && d >= from && d <= to) { up += v.up || 0; down += v.down || 0; }
    }
    return { up, down };
  };
  const buckets = [];
  if (range === 0) {
    for (let back = 6; back >= 0; back--) {
      const d = addDays(today, -back);
      const v = map.get(dayKey(d));
      buckets.push({ label: WEEKDAY_SHORT[d.getDay()], up: v ? v.up || 0 : 0, down: v ? v.down || 0 : 0 });
    }
  } else if (range === 1) {
    const ws = weekStart(today);
    for (let back = 5; back >= 0; back--) {
      const start = addDays(ws, -7 * back);
      const end = addDays(start, 6);
      const s = sumRange(start, end);
      buckets.push({ label: faWeekLabel(start), up: s.up, down: s.down });
    }
  } else {
    const ms = monthStart(today);
    for (let back = 5; back >= 0; back--) {
      const start = new Date(ms.getFullYear(), ms.getMonth() - back, 1);
      const end = new Date(start.getFullYear(), start.getMonth() + 1, 0);
      const s = sumRange(start, end);
      buckets.push({ label: faMonthLabel(start), up: s.up, down: s.down });
    }
  }
  return { buckets, total: daysTotal };
}

function usageTotals(usage, today = new Date()) {
  const ws = weekStart(today);
  const ms = monthStart(today);
  let todayTotal = 0, weekTotal = 0, monthTotal = 0, allTotal = 0;
  for (const u of usage || []) {
    const d = parseDay(u.date);
    if (!d) continue;
    const t = (u.up || 0) + (u.down || 0);
    allTotal += t;
    if (sameDay(d, today)) todayTotal += t;
    if (d >= ws && d <= today) weekTotal += t;
    if (d >= ms && d <= today) monthTotal += t;
  }
  return { todayTotal, weekTotal, monthTotal, allTotal };
}

/* ------------------------------------------------------------------ charts */

function cssVar(name) {
  return getComputedStyle(document.documentElement).getPropertyValue(name).trim() || '#d7b99a';
}

function setupCanvas(canvas) {
  const dpr = Math.min(window.devicePixelRatio || 1, 2);
  const rect = canvas.getBoundingClientRect();
  const w = Math.max(1, Math.round(rect.width));
  const h = Math.max(1, Math.round(rect.height));
  if (canvas.width !== Math.round(w * dpr) || canvas.height !== Math.round(h * dpr)) {
    canvas.width = Math.round(w * dpr);
    canvas.height = Math.round(h * dpr);
  }
  const ctx = canvas.getContext('2d');
  ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
  return { ctx, w, h };
}

function smoothLine(ctx, pts) {
  if (!pts.length) return;
  ctx.moveTo(pts[0].x, pts[0].y);
  for (let i = 1; i < pts.length; i++) {
    const p = pts[i - 1], c = pts[i];
    const mid = (p.x + c.x) / 2;
    ctx.bezierCurveTo(mid, p.y, mid, c.y, c.x, c.y);
  }
}

function drawGraph() {
  const canvas = document.getElementById('graphCanvas');
  if (!canvas || !state) return;
  const wrap = canvas.parentElement;
  if (wrap) wrap.classList.toggle('has-data', (state.speedHistory || []).length >= 2);
  const { ctx, w, h } = setupCanvas(canvas);
  ctx.clearRect(0, 0, w, h);
  const primary = cssVar('--primary');
  const green = cssVar('--green');
  const outline = cssVar('--outline');
  const data = (state.speedHistory || []).slice(-48);
  // Faint guide lines.
  ctx.lineWidth = 1;
  ctx.strokeStyle = hexA(outline, 0.3);
  for (const f of [0.35, 0.7]) {
    ctx.beginPath(); ctx.moveTo(0, h * f); ctx.lineTo(w, h * f); ctx.stroke();
  }
  const idle = document.getElementById('graphIdle');
  if (idle) idle.classList.toggle('hidden', data.length >= 2);
  if (data.length < 2) return;
  const peak = Math.max(...data.map((s) => Math.max(s.down || 0, s.up || 0)), 8 * 1024);
  const pts = (key) => data.map((s, i) => {
    const frac = Math.max(0, Math.min(1, (s[key] || 0) / peak)) ** 0.6;
    return { x: (w / (data.length - 1)) * i, y: h - frac * h * 0.92 - 2 };
  });
  const downPts = pts('down');
  const upPts = pts('up');
  // Area fill for download.
  const grad = ctx.createLinearGradient(0, 0, 0, h);
  grad.addColorStop(0, hexA(primary, 0.32));
  grad.addColorStop(1, hexA(primary, 0.02));
  ctx.beginPath();
  smoothLine(ctx, downPts);
  ctx.lineTo(w, h); ctx.lineTo(0, h); ctx.closePath();
  ctx.fillStyle = grad; ctx.fill();
  // Download line.
  ctx.beginPath(); smoothLine(ctx, downPts);
  ctx.strokeStyle = primary; ctx.lineWidth = 2.2; ctx.lineJoin = 'round'; ctx.lineCap = 'round'; ctx.stroke();
  // Upload line.
  ctx.beginPath(); smoothLine(ctx, upPts);
  ctx.strokeStyle = hexA(green, 0.85); ctx.lineWidth = 1.5; ctx.stroke();
  // Newest value dot.
  const last = downPts[downPts.length - 1];
  if (state.connState === 'CONNECTED') {
    ctx.beginPath(); ctx.arc(last.x, last.y, 7, 0, Math.PI * 2);
    ctx.fillStyle = hexA(primary, 0.22); ctx.fill();
  }
  ctx.beginPath(); ctx.arc(last.x, last.y, 2.6, 0, Math.PI * 2);
  ctx.fillStyle = primary; ctx.fill();
}

function hexA(color, alpha) {
  const c = String(color || '').trim();
  let r = 215, g = 185, b = 154;
  if (/^#[0-9a-f]{6}$/i.test(c)) {
    r = parseInt(c.slice(1, 3), 16); g = parseInt(c.slice(3, 5), 16); b = parseInt(c.slice(5, 7), 16);
  } else if (/^#[0-9a-f]{3}$/i.test(c)) {
    r = parseInt(c[1] + c[1], 16); g = parseInt(c[2] + c[2], 16); b = parseInt(c[3] + c[3], 16);
  }
  return `rgba(${r}, ${g}, ${b}, ${alpha})`;
}

function drawUsageChart(buckets, progress) {
  const canvas = document.getElementById('usageCanvas');
  if (!canvas) return;
  const { ctx, w, h } = setupCanvas(canvas);
  ctx.clearRect(0, 0, w, h);
  const primary = cssVar('--primary');
  const tan = cssVar('--tan');
  const outline = cssVar('--outline');
  ctx.lineWidth = 1;
  ctx.setLineDash([5, 8]);
  ctx.strokeStyle = hexA(outline, 0.26);
  for (const f of [0.25, 0.5, 0.75]) {
    const y = h * (1 - f);
    ctx.beginPath(); ctx.moveTo(0, y); ctx.lineTo(w, y); ctx.stroke();
  }
  ctx.setLineDash([]);
  ctx.strokeStyle = hexA(outline, 0.55);
  ctx.beginPath(); ctx.moveTo(0, h - 1); ctx.lineTo(w, h - 1); ctx.stroke();
  if (!buckets || !buckets.length) return;
  const max = Math.max(1, ...buckets.map((b) => (b.up || 0) + (b.down || 0)));
  const slot = w / buckets.length;
  const barW = Math.min(slot * 0.5, 36);
  const usable = h - 8;
  const roundRect = (x, y, rw, rh, r) => {
    const rr = Math.min(r, rw / 2, rh / 2);
    ctx.beginPath();
    ctx.moveTo(x + rr, y); ctx.lineTo(x + rw - rr, y); ctx.quadraticCurveTo(x + rw, y, x + rw, y + rr);
    ctx.lineTo(x + rw, y + rh - rr); ctx.quadraticCurveTo(x + rw, y + rh, x + rw - rr, y + rh);
    ctx.lineTo(x + rr, y + rh); ctx.quadraticCurveTo(x, y + rh, x, y + rh - rr);
    ctx.lineTo(x, y + rr); ctx.quadraticCurveTo(x, y, x + rr, y); ctx.closePath();
  };
  buckets.forEach((b, i) => {
    const total = (b.up || 0) + (b.down || 0);
    const bh = usable * (total / max) * progress;
    if (bh <= 0.5) return;
    const x = i * slot + (slot - barW) / 2;
    const y = h - bh;
    const downShare = total > 0 ? (b.down || 0) / total : 0;
    const dh = bh * downShare;
    const uh = bh - dh;
    const radius = barW / 2.7;
    if (dh > 0.5) { roundRect(x, y + uh, barW, dh, radius); ctx.fillStyle = primary; ctx.fill(); }
    if (uh > 0.5) { roundRect(x, y, barW, uh, radius); ctx.fillStyle = tan; ctx.fill(); }
  });
}

function animateUsageChart(buckets) {
  const start = performance.now();
  const duration = 650;
  cancelAnimationFrame(animateUsageChart._raf || 0);
  const step = (now) => {
    if (!document.getElementById('usageCanvas')) return;
    const t = Math.min(1, (now - start) / duration);
    const eased = 1 - Math.pow(1 - t, 3);
    drawUsageChart(buckets, eased);
    if (t < 1) animateUsageChart._raf = requestAnimationFrame(step);
  };
  animateUsageChart._raf = requestAnimationFrame(step);
}

/* ------------------------------------------------------------- shared pieces */

function switcherHtml() {
  return `<div class="switcher" role="tablist" aria-label="جابه‌جایی بین ARAL و FOX">
    <button type="button" class="switch-side ${ui.app === 'aral' ? 'active' : ''}" data-act="switchApp" data-app="aral" title="ARAL" aria-label="ARAL" role="tab" aria-selected="${ui.app === 'aral'}"><img src="../assets/aral_logo.png" alt=""></button>
    <button type="button" class="switch-side ${ui.app === 'fox' ? 'active' : ''}" data-act="switchApp" data-app="fox" title="FOX" aria-label="FOX" role="tab" aria-selected="${ui.app === 'fox'}">${ic('public', 's18')}</button>
  </div>`;
}

function themeToggleHtml() {
  const dark = state.settings.darkTheme;
  const label = dark ? 'حالت روشن' : 'حالت تاریک';
  return `<button type="button" class="theme-toggle" data-act="toggleTheme" title="${label}" aria-label="${label}">${ic(dark ? 'light_mode' : 'dark_mode', 's22')}</button>`;
}

function statusChipHtml() {
  const c = state.connState;
  return `<div class="status-chip ${c}"><span class="dot"></span>${connLabel(c)}</div>`;
}

function topbarHtml(title, subtitle) {
  return `<header class="topbar">
    <div class="topbar-title"><h1>${esc(title)}</h1><p>${esc(subtitle)}</p></div>
    <div class="top-actions">${switcherHtml()}${themeToggleHtml()}${statusChipHtml()}</div>
  </header>`;
}

function connectButtonHtml(conn) {
  const icon = conn === 'CONNECTED' ? 'power_settings_new' : 'shield';
  const label = conn === 'CONNECTED' ? 'قطع اتصال' : conn === 'CONNECTING' ? 'در حال اتصال…' : conn === 'STOPPING' ? 'در حال قطع…' : 'اتصال';
  return `<div class="connect-wrap ${conn}">
    <div class="ripple r1"></div><div class="ripple r2"></div>
    <div class="radar"></div><div class="halo"></div>
    <button type="button" class="connect-btn" data-act="toggleConnect" aria-label="${label}">
      ${ic(icon, 's38')}
      <span class="connect-label">${label}</span>
      ${conn === 'CONNECTED' ? `<span class="connect-time" data-tick="timer">${fmtDur(state.timerSeconds)}</span>` : ''}
    </button>
  </div>`;
}

function graphCardHtml() {
  const data = state.speedHistory || [];
  return `<div class="card graph-card">
    <div class="graph-head"><span class="t">وضعیت اتصال</span></div>
    <div class="graph-wrap">
      <canvas id="graphCanvas"></canvas>
      <div class="graph-idle ${data.length >= 2 ? 'hidden' : ''}" id="graphIdle">پس از اتصال، نمودار زنده</div>
    </div>
    <div class="graph-legend">
      <span><i class="legend-dot" style="background:var(--primary)"></i>دانلود <span class="mono" data-tick="down-graph">${fmtSpeed(state.downSpeed)}</span></span>
      <span><i class="legend-dot" style="background:var(--green)"></i>آپلود <span class="mono" data-tick="up-graph">${fmtSpeed(state.upSpeed)}</span></span>
    </div>
  </div>`;
}

function trafficCardHtml(pingValue) {
  return `<div class="traffic-card depth">
    <div class="metric">
      <div class="metric-label">${ic('arrow_downward', 's14')} دانلود</div>
      <div class="metric-value" data-tick="down">${fmtSpeed(state.downSpeed)}</div>
    </div>
    <div class="metric-divider"></div>
    <div class="metric">
      <div class="metric-label">${ic('arrow_upward', 's14')} آپلود</div>
      <div class="metric-value" data-tick="up">${fmtSpeed(state.upSpeed)}</div>
    </div>
    <div class="metric-divider"></div>
    <div class="metric">
      <div class="metric-label">${ic('speed', 's14')} پینگ</div>
      <div class="metric-value">${fmtPing(pingValue)}</div>
    </div>
  </div>`;
}

function wireframeGlobeSvg() {
  return `<svg viewBox="0 0 200 200" fill="none" stroke="currentColor" stroke-width="0.9">
    <circle cx="100" cy="100" r="72"/>
    <ellipse cx="100" cy="100" rx="30" ry="72"/>
    <ellipse cx="100" cy="100" rx="58" ry="72" opacity="0.65"/>
    <ellipse cx="100" cy="100" rx="72" ry="26"/>
    <ellipse cx="100" cy="100" rx="72" ry="52" opacity="0.65"/>
    <path d="M28 100h144" opacity="0.55"/>
  </svg>`;
}

function sideStatusHtml() {
  const c = state.connState;
  const sp = state.systemProxy || {};
  const ports = sp.applied && sp.socksPort
    ? `<div class="side-ports">SOCKS 127.0.0.1:${sp.socksPort}<br>HTTP 127.0.0.1:${sp.httpPort || ''}</div>`
    : '';
  const proxyLine = c === 'CONNECTED'
    ? `<div class="side-proxy">${ic(sp.applied ? 'check_circle' : 'info', 's14')}${sp.applied ? 'پروکسی سیستم فعال است' : 'پروکسی محلی فعال است'}</div>`
    : '';
  return `<div class="side-card">
    <div class="side-card-title">وضعیت اتصال</div>
    <div class="side-state ${c}"><span class="dot"></span>${connLabel(c)}</div>
    ${ports}${proxyLine}
  </div>`;
}

function sidebarHtml() {
  const isFox = ui.app === 'fox';
  const aralTabs = [
    ['home', 'خانه', 'home'], ['servers', 'کانفیگ‌ها', 'dns'], ['usage', 'مصرف', 'insights'], ['settings', 'تنظیمات', 'settings'],
  ];
  const foxTabs = [
    ['home', 'خانه', 'home'], ['servers', 'سرورها', 'dns'], ['accounts', 'حساب‌ها', 'person'], ['settings', 'تنظیمات', 'settings'],
  ];
  const tabs = isFox ? foxTabs : aralTabs;
  const active = isFox ? ui.foxTab : ui.aralTab;
  const badges = { servers: state.profiles.length || '', accounts: (state.fox.accounts || []).length || '' };
  const brand = isFox
    ? `<div class="brand-logo fox">${ic('public', 's24')}</div>`
    : `<img class="brand-logo" src="../assets/aral_logo.png" alt="ARAL VPN">`;
  return `<aside class="sidebar">
    <div class="brand">${brand}<div class="brand-text"><div class="brand-name">${isFox ? 'FOX' : 'ARAL VPN'}</div><div class="brand-sub">${isFox ? 'وی‌پی‌ان فایرفاکس' : 'کلاینت Xray'}</div></div></div>
    <nav class="nav" aria-label="${isFox ? 'منوی FOX' : 'منوی ARAL'}">
      <div class="nav-label">${isFox ? 'برنامهٔ FOX' : 'برنامهٔ ARAL'}</div>
      ${tabs.map(([key, label, icon], i) => `<button type="button" class="nav-item ${active === i ? 'active' : ''}" data-act="nav" data-app="${isFox ? 'fox' : 'aral'}" data-tab="${i}"><span class="nav-icon">${ic(icon, 's20')}</span><span>${label}</span>${badges[key] ? `<span class="badge">${badges[key]}</span>` : ''}</button>`).join('')}
    </nav>
    <div class="side-spacer"></div>
    ${sideStatusHtml()}
    <div class="side-foot"><b>ARAL VPN</b> • نسخهٔ ${esc(state.version)} دسکتاپ</div>
  </aside>`;
}

/* -------------------------------------------------------------- ARAL screens */

function renderAralHome() {
  const conn = state.connState;
  const sel = state.selectedProfile;
  const pings = state.pings || {};
  const ping = sel ? pings[sel.id] : null;
  const profiles = state.profiles || [];
  const chips = profiles.map((p) => `<button type="button" class="chip ${sel && sel.id === p.id ? 'selected' : ''}" data-act="selectProfile" data-id="${esc(p.id)}" title="${esc(p.name)}">${pingDot(pings[p.id])}<span class="txt">${esc(p.name)}</span></button>`).join('');
  const caption = conn === 'CONNECTED' && sel ? `متصل به ${sel.name}` : conn === 'CONNECTED' ? 'متصل است' : 'برای اتصال روی دکمه بزنید';
  return `<div class="home-grid fade-in">
    <section class="hero-card ${conn === 'CONNECTED' ? 'connected' : ''}">
      <div class="hero-backdrop"><div class="globe">${wireframeGlobeSvg()}</div><div class="grid-floor"></div></div>
      <div class="hero-eyebrow"><span class="dot"></span>${esc(connLabel(conn))}${sel ? ` • ${esc(sel.name)}` : ''}</div>
      ${connectButtonHtml(conn)}
      <div class="connect-caption">${esc(caption)}</div>
      ${trafficCardHtml(ping)}
    </section>
    <section class="stack">
      ${graphCardHtml()}
      <button type="button" class="btn btn-tonal btn-lg btn-block" data-act="fastest">
        ${ic(state.fastestRunning ? 'close' : 'bolt', 's18')}${state.fastestRunning ? 'لغو تست' : 'انتخاب سریع‌ترین سرور'}
      </button>
      <div class="selected-box">
        <div class="selected-label">${sel ? `سرور انتخاب‌شده: ${esc(sel.name)}` : 'هیچ کانفیگی موجود نیست. ابتدا کانفیگی انتخاب یا اضافه کنید.'}</div>
        ${profiles.length ? `<div class="chips" style="flex-wrap:nowrap;overflow-x:auto;padding-bottom:6px">${chips}</div>` : ''}
      </div>
    </section>
  </div>`;
}

function subUsageMini(sub) {
  if (!sub) return '';
  const expire = Number(sub.expire) || 0;
  const total = Number(sub.total) || 0;
  const used = (Number(sub.upload) || 0) + (Number(sub.download) || 0);
  let expiryText = '';
  if (expire > 0) {
    const days = Math.floor((expire * 1000 - Date.now()) / 86400000);
    expiryText = days < 0 ? ' • منقضی شده' : ` • ${days} روز باقی‌مانده`;
  }
  if (total <= 0 && !expiryText) return '';
  if (total > 0) {
    const frac = Math.max(0, Math.min(1, used / total));
    return `<div class="usage-mini">
      <div class="usage-mini-bar"><i class="${frac > 0.9 ? 'hot' : ''}" style="width:${(frac * 100).toFixed(1)}%"></i></div>
      <div class="usage-mini-text">${fmtSize(used)} از ${fmtSize(total)}${expiryText}</div>
    </div>`;
  }
  return `<div class="usage-mini"><div class="usage-mini-text">${expiryText.replace(' • ', '')}</div></div>`;
}

function configCardHtml(p, groupKey) {
  const ping = (state.pings || {})[p.id];
  const sel = state.selectedProfile && state.selectedProfile.id === p.id;
  const flag = flagEmoji((state.countryCodes || {})[p.address]);
  return `<div class="config-card ${sel ? 'selected' : ''}" data-act="selectProfile" data-id="${esc(p.id)}" role="button" tabindex="0">
    ${pingDot(ping)}
    <div class="config-copy">
      <div class="config-name">${esc(p.name)}</div>
      <div class="config-meta">${flag ? `<span class="flag">${flag}</span>` : ''}<span>${esc(String(p.protocol || '').toUpperCase())}</span><span>•</span><span class="addr">${esc(p.address)}</span></div>
    </div>
    <button type="button" class="ping-btn" data-act="pingProfile" data-id="${esc(p.id)}" title="پینگ">${fmtPing(ping)}</button>
    ${sel ? `<span class="selected-check">${ic('check_circle', 's20')}</span>` : ''}
    <button type="button" class="icon-btn sm" data-act="shareProfile" data-id="${esc(p.id)}" title="اشتراک‌گذاری">${ic('share', 's18')}</button>
    <button type="button" class="icon-btn sm danger" data-act="deleteProfile" data-id="${esc(p.id)}" title="حذف">${ic('delete', 's18')}</button>
  </div>`;
}

function renderAralConfigs() {
  const profiles = state.profiles || [];
  const subs = [...(state.subs || [])].sort((a, b) => Number(!!b.pinned) - Number(!!a.pinned));
  const subProfiles = profiles.filter((p) => p.source === 'sub');
  const manualProfiles = profiles.filter((p) => p.source === 'manual');
  const pings = state.pings || {};
  const best = profiles.map((p) => ({ p, ms: pings[p.id] })).filter((x) => x.ms != null && x.ms >= 0).sort((a, b) => a.ms - b.ms).map((x) => x.p);
  const pubProfiles = subProfiles.filter((p) => p.groupName === state.publicSubName);
  const groups = [];
  groups.push({ id: 'best', name: 'بهترین پینگ‌ها', profiles: best, syncable: false, emptyText: 'هنوز پینگی ثبت نشده است؛ «تست همه» را بزنید.', groupKey: 'best', subscription: null, isPublic: false });
  groups.push({ id: 'public', name: 'ساب عمومی', profiles: pubProfiles, syncable: true, emptyText: state.syncingPublic ? 'در حال دریافت کانفیگ‌های عمومی…' : 'هنوز کانفیگ عمومی دریافت نشده؛ دکمهٔ به‌روزرسانی را بزنید.', groupKey: state.publicSubName, subscription: { name: 'ساب عمومی', url: PUBLIC_SUB_URL, upload: 0, download: 0, total: 0, expire: 0, pinned: false }, isPublic: true });
  for (const sub of subs) {
    groups.push({ id: `sub:${sub.name}`, name: sub.name, profiles: subProfiles.filter((p) => p.groupName === sub.name), syncable: true, groupKey: sub.name, subscription: sub, isPublic: false });
  }
  if (manualProfiles.length) groups.push({ id: 'manual', name: 'کانفیگ‌های دستی', profiles: manualProfiles, syncable: false, groupKey: 'manual', subscription: null, isPublic: false });

  const anyTesting = state.pingAllRunning || state.pingingSubName;
  const menuKey = 'configs-menu';
  let html = `<div class="fade-in">
    <div class="toolbar">
      <div class="toolbar-info">
        <div class="t">${state.pingAllRunning && state.pingProgress.total > 0 ? `در حال تست پینگ… ${state.pingProgress.done} از ${state.pingProgress.total}` : 'کانفیگ‌ها'}</div>
        <div class="s ${state.pingAllRunning ? 'accent' : ''}">${profiles.length ? `${profiles.length} کانفیگ` : 'هنوز کانفیگی اضافه نشده است'}</div>
      </div>
      <button type="button" class="btn ${anyTesting ? 'btn-danger' : 'btn-tonal'}" data-act="pingAll">
        ${ic(anyTesting ? 'close' : 'network_check', 's18')}${anyTesting ? 'لغو تست' : 'تست همه'}
      </button>
      <div class="menu-wrap" data-menu-root>
        <button type="button" class="icon-btn" data-act="openMenu" data-menu="${menuKey}" title="گزینه‌های بیشتر">${ic('more_vert', 's22')}</button>
        ${ui.menu === menuKey ? `<div class="menu">
          <button type="button" class="menu-item" data-act="syncAll" ${state.syncingSubs || state.syncingSubName || state.syncingPublic ? 'disabled' : ''}>${ic('refresh', 's18')}همگام‌سازی همه</button>
          <button type="button" class="menu-item" data-act="openAddSub">${ic('cloud_sync', 's18')}افزودن سابسکریپشن</button>
        </div>` : ''}
      </div>
      <button type="button" class="btn btn-primary" data-act="openAddOptions">${ic('add', 's18')}افزودن</button>
    </div>`;

  if (!profiles.length && !subs.length) {
    html += `<div class="empty-state">
      ${ic('dns', 's38')}
      <div>هنوز کانفیگی اضافه نشده است.<br>با دکمهٔ «افزودن» یک سابسکریپشن یا کانفیگ اضافه کنید، یا فهرست عمومی را دریافت کنید.</div>
      <button type="button" class="btn btn-tonal" data-act="syncPublic" ${state.syncingPublic ? 'disabled' : ''}>${state.syncingPublic ? '<span class="spinner sm"></span>' : ic('refresh', 's18')}دریافت ساب عمومی</button>
    </div>`;
  } else {
    for (const g of groups) {
      const expanded = ui.expandedGroups.includes(g.id);
      const sortByPing = (state.sortedGroups || []).includes(g.groupKey);
      const shown = sortByPing
        ? [...g.profiles].sort((a, b) => {
          const pa = pings[a.id] != null && pings[a.id] >= 0 ? pings[a.id] : Number.MAX_SAFE_INTEGER;
          const pb = pings[b.id] != null && pings[b.id] >= 0 ? pings[b.id] : Number.MAX_SAFE_INTEGER;
          return pa - pb;
        })
        : g.profiles;
      const syncing = g.id === 'public' ? state.syncingPublic : state.syncingSubName === g.groupKey;
      const pinging = state.pingingSubName === g.groupKey;
      const sub = g.subscription;
      const gmKey = `group:${g.id}`;
      const subMenu = sub ? `<div class="menu-wrap" data-menu-root>
          <button type="button" class="icon-btn sm" data-act="openMenu" data-menu="${esc(gmKey)}" title="گزینه‌های بیشتر">${ic('more_vert', 's20')}</button>
          ${ui.menu === gmKey ? `<div class="menu">
            <button type="button" class="menu-item" data-act="qrSub" data-name="${esc(sub.name)}">${ic('qr_code', 's18')}نمایش QR ساب</button>
            <button type="button" class="menu-item" data-act="shareSub" data-name="${esc(sub.name)}">${ic('share', 's18')}ارسال ساب</button>
            <button type="button" class="menu-item" data-act="downloadSub" data-name="${esc(g.groupKey)}">${ic('download', 's18')}دانلود فایل</button>
            <button type="button" class="menu-item ${sortByPing ? 'selected' : ''}" data-act="toggleGroupSort" data-key="${esc(g.groupKey)}">${ic('sort', 's18')}${sortByPing ? 'مرتب‌شده بر اساس پینگ' : 'مرتب‌سازی بر اساس پینگ'}</button>
            ${!g.isPublic ? `<div class="menu-sep"></div>
              <button type="button" class="menu-item" data-act="editSub" data-name="${esc(sub.name)}">${ic('edit', 's18')}ویرایش ساب</button>
              <button type="button" class="menu-item ${sub.pinned ? 'selected' : ''}" data-act="pinSub" data-name="${esc(sub.name)}">${ic('push_pin', 's18')}${sub.pinned ? 'برداشتن پین' : 'پین کردن'}</button>
              <button type="button" class="menu-item danger" data-act="askDeleteSub" data-name="${esc(sub.name)}">${ic('delete', 's18')}حذف</button>` : ''}
          </div>` : ''}
        </div>` : '';
      html += `<div class="group card">
        <div class="group-head" data-act="toggleGroup" data-id="${esc(g.id)}">
          <div class="group-avatar">${ic('dns', 's18')}</div>
          <div class="group-copy">
            <div class="group-name">${sub && sub.pinned ? `<span class="pin">${ic('push_pin', 's14')}</span>` : ''}${esc(g.name)}</div>
            <div class="group-sub ${pinging ? 'accent' : ''}">${pinging && state.pingProgress.total > 0 ? `${state.pingProgress.done} از ${state.pingProgress.total}` : `${g.profiles.length} کانفیگ`}</div>
            ${subUsageMini(sub)}
          </div>
          <div class="group-actions">
            ${g.syncable ? `<button type="button" class="icon-btn sm" data-act="syncGroup" data-name="${esc(g.groupKey)}" data-public="${g.id === 'public' ? '1' : ''}" title="به‌روزرسانی این اشتراک" ${(state.syncingSubName && !syncing) || state.syncingSubs ? 'disabled' : ''}>${syncing ? '<span class="spinner sm"></span>' : ic('refresh', 's18')}</button>` : ''}
            ${g.syncable ? `<button type="button" class="icon-btn sm ${pinging ? 'danger' : ''}" data-act="pingGroup" data-name="${esc(g.groupKey)}" title="${pinging ? 'لغو تست' : 'پینگ این اشتراک'}" ${state.pingAllRunning ? 'disabled' : ''}>${pinging ? ic('close', 's18') : ic('network_check', 's18')}</button>` : ''}
            ${subMenu}
            <span class="chev ${expanded ? 'open' : ''}">${ic('expand_more', 's20')}</span>
          </div>
        </div>
        ${expanded ? `<div class="group-body">
          ${shown.length ? shown.map((p) => configCardHtml(p, g.groupKey)).join('') : `<div class="hint" style="padding:8px 12px 6px">${esc(g.emptyText || 'کانفیگی در این گروه نیست؛ دکمه به‌روزرسانی را بزنید.')}</div>`}
        </div>` : ''}
      </div>`;
    }
  }
  html += '</div>';
  return html;
}

function renderAralUsage() {
  const range = ui.usageRange;
  const today = new Date();
  const { buckets } = usageBuckets(state.usage || [], range, today);
  const periodTotal = buckets.reduce((a, b) => a + b.up + b.down, 0);
  const periodDown = buckets.reduce((a, b) => a + b.down, 0);
  const periodUp = buckets.reduce((a, b) => a + b.up, 0);
  const totals = usageTotals(state.usage || [], today);
  const rangeLabels = ['روزانه', 'هفتگی', 'ماهانه'];
  return `<div class="settings-grid fade-in" style="grid-template-columns:minmax(0,1.15fr) minmax(0,.85fr)">
    <section class="card usage-summary">
      <div class="usage-period">مصرف این دوره</div>
      <div class="usage-total">${fmtSize(periodTotal)}</div>
      <div class="usage-legend">
        <span><i class="legend-dot" style="background:var(--primary)"></i>دانلود ${fmtSize(periodDown)}</span>
        <span><i class="legend-dot" style="background:var(--tan)"></i>آپلود ${fmtSize(periodUp)}</span>
      </div>
      <div class="usage-chart-wrap">
        <canvas id="usageCanvas"></canvas>
        ${periodTotal === 0 ? '<div class="usage-empty">هنوز ترافیکی ثبت نشده است</div>' : ''}
      </div>
      <div class="usage-labels">${buckets.map((b) => `<span>${esc(b.label)}</span>`).join('')}</div>
      <div class="range-selector">${rangeLabels.map((l, i) => `<button type="button" class="${i === range ? 'active' : ''}" data-act="setUsageRange" data-range="${i}">${l}</button>`).join('')}</div>
    </section>
    <section class="card pad">
      <div class="stat-row"><span class="l">امروز</span><span class="v">${fmtSize(totals.todayTotal)}</span></div>
      <div class="stat-row"><span class="l">این هفته</span><span class="v">${fmtSize(totals.weekTotal)}</span></div>
      <div class="stat-row"><span class="l">این ماه</span><span class="v">${fmtSize(totals.monthTotal)}</span></div>
      <div class="stat-row"><span class="l">کل مصرف</span><span class="v">${fmtSize(totals.allTotal)}</span></div>
      <div class="usage-hint mt-12">مصرف فقط زمانی شمرده می‌شود که اتصال VPN از ARAL برقرار باشد.</div>
    </section>
  </div>`;
}

function sitePingCardHtml() {
  const values = state.sitePings || {};
  return `<div class="card settings-card">
    <div class="row"><h3 class="grow">تست پینگ سایت‌ها</h3>
      <button type="button" class="btn btn-ghost btn-sm" data-act="startSitePing">${state.sitePingRunning ? 'توقف' : 'شروع تست'}</button>
    </div>
    <div class="site-grid">
      ${SITE_NAMES.map((n) => `<div class="site-cell">${pingDot(values[n])}<span class="name">${n}</span><span class="ms">${fmtPing(values[n])}</span></div>`).join('')}
    </div>
  </div>`;
}

function renderAralSettings() {
  const s = state.settings;
  const sp = state.systemProxy || {};
  return `<div class="settings-grid fade-in">
    <div class="settings-col">
      <section class="card settings-card">
        <h3>تنظیمات اتصال</h3>
        <div class="field"><label for="setSocksPort">پورت SOCKS محلی</label><input class="input mono" id="setSocksPort" data-model="socksPort" inputmode="numeric" maxlength="5" value="${esc(modelVal('socksPort', s.socksPort))}"></div>
        <div class="field"><label for="setTestUrl">آدرس تست اتصال</label><input class="input ltr" id="setTestUrl" data-model="testUrl" value="${esc(modelVal('testUrl', s.testUrl))}"></div>
        <div class="field"><label for="setRemoteDns">دی‌ان‌اس ریموت</label><input class="input ltr" id="setRemoteDns" data-model="remoteDns" value="${esc(modelVal('remoteDns', s.remoteDns))}"></div>
        <button type="button" class="btn btn-primary btn-block" data-act="saveSettings">ذخیره</button>
      </section>
      <section class="card settings-card" style="gap:2px">
        <div class="toggle-row"><div class="copy"><div class="t">اتصال خودکار هنگام باز شدن برنامه</div><div class="s">در نسخهٔ دسکتاپ، جایگزین اتصال خودکار پس از روشن شدن گوشی.</div></div><button type="button" class="switch ${s.autoConnect ? 'on' : ''}" role="switch" aria-checked="${!!s.autoConnect}" data-act="setAutoConnect">${'<span class="knob"></span>'}</button></div>
        <div class="divider"></div>
        <div class="toggle-row"><div class="copy"><div class="t">عبور مستقیم ترافیک داخلی (LAN)</div><div class="s">آدرس‌های شبکهٔ محلی از پروکسی عبور نمی‌کنند.</div></div><button type="button" class="switch ${s.bypassLan ? 'on' : ''}" role="switch" aria-checked="${!!s.bypassLan}" data-act="setBypassLan"><span class="knob"></span></button></div>
        <div class="divider"></div>
        <div class="toggle-row"><div class="copy"><div class="t">به‌روزرسانی روزانهٔ اشتراک‌ها</div><div class="s">هنگام باز شدن برنامه، سابسکریپشن‌های قدیمی‌تر از یک روز خودکار به‌روز می‌شوند.</div></div><button type="button" class="switch ${s.autoSyncSubs ? 'on' : ''}" role="switch" aria-checked="${!!s.autoSyncSubs}" data-act="setAutoSyncSubs"><span class="knob"></span></button></div>
        <div class="divider"></div>
        <div class="toggle-row"><div class="copy"><div class="t">اعمال پروکسی روی سیستم</div><div class="s">${sp.supported ? 'هنگام اتصال، پروکسی سیستم به SOCKS محلی اشاره می‌کند و هنگام قطع به حالت قبل برمی‌گردد.' : `در این محیط تنظیم پروکسی سیستم در دسترس نیست${sp.hint ? ` (${esc(sp.hint)})` : ''}؛ فقط پروکسی محلی فعال می‌شود.`}</div></div><button type="button" class="switch ${s.applySystemProxy ? 'on' : ''}" role="switch" aria-checked="${!!s.applySystemProxy}" data-act="setApplySystemProxy"><span class="knob"></span></button></div>
        <div class="divider"></div>
        <button type="button" class="btn btn-ghost" style="align-self:flex-start" data-act="openLogs">${ic('terminal', 's18')}نمایش گزارش</button>
      </section>
      ${sitePingCardHtml()}
    </div>
    <div class="settings-col">
      <section class="card about-card">
        <img class="about-logo" src="../assets/aral_logo.png" alt="ARAL VPN">
        <div class="about-name">ARAL VPN</div>
        <div class="about-ver">نسخهٔ ${esc(state.version)} دسکتاپ</div>
        <div class="about-tag">کلاینت مدرن و سبک مبتنی بر Xray</div>
        <button type="button" class="btn btn-primary btn-block mt-12" data-act="openUrl" data-url="${RELEASE_URL}">${ic('download', 's18')}دانلود آخرین نسخه</button>
      </section>
      <section class="card pad" style="padding:14px 12px 10px">
        <h3 style="margin:0 6px 6px;font-size:14.5px;font-weight:600">تماس با ما</h3>
        <button type="button" class="contact-row" data-act="openUrl" data-url="https://github.com/Aral-Dev"><span class="contact-avatar">${ic('code', 's18')}</span><span class="grow"><span class="t" style="display:block">GitHub</span><span class="s" style="display:block">github.com/Aral-Dev</span></span><span class="open">${ic('open_in_new', 's16')}</span></button>
        <div class="divider" style="margin:0 6px"></div>
        <button type="button" class="contact-row" data-act="openUrl" data-url="https://aral.kdns.fr"><span class="contact-avatar">${ic('public', 's18')}</span><span class="grow"><span class="t" style="display:block">وب‌سایت</span><span class="s" style="display:block">aral.kdns.fr</span></span><span class="open">${ic('open_in_new', 's16')}</span></button>
        <div class="divider" style="margin:0 6px"></div>
        <button type="button" class="contact-row" data-act="openUrl" data-url="https://t.me/AralDev"><span class="contact-avatar">${ic('send', 's18')}</span><span class="grow"><span class="t" style="display:block">تلگرام</span><span class="s" style="display:block">@AralDev</span></span><span class="open">${ic('open_in_new', 's16')}</span></button>
        <div class="team-line">ساخته‌شده با ❤️ توسط تیم ARAL</div>
      </section>
    </div>
  </div>`;
}

function aralSubtitle() {
  switch (ui.aralTab) {
    case 0: return state.connState === 'CONNECTED' && state.selectedProfile ? `متصل به ${state.selectedProfile.name}` : 'کلاینت Xray برای دسکتاپ';
    case 1: return 'کانفیگ‌ها، سابسکریپشن‌ها و انتخاب سرور';
    case 2: return 'مصرف دادهٔ دستگاه از طریق تونل ARAL';
    default: return 'اتصال، پروکسی سیستم و اطلاعات برنامه';
  }
}

/* -------------------------------------------------------------- ARAL modals */

function modalHead(icon, title, sub) {
  return `<div class="modal-head"><div class="modal-icon">${ic(icon, 's22')}</div><div class="modal-head-copy"><div class="modal-title">${esc(title)}</div>${sub ? `<div class="modal-sub">${esc(sub)}</div>` : ''}</div><button type="button" class="icon-btn" data-act="closeModal" title="بستن">${ic('close', 's20')}</button></div>`;
}

function renderAralModal(m) {
  if (!m) return '';
  if (m.type === 'addOptions') {
    return `<div class="overlay" data-act="overlayClick"><div class="modal">
      ${modalHead('add', 'افزودن', 'یک راه را انتخاب کنید')}
      <div class="add-options">
        <button type="button" class="option-row" data-act="openAddSub"><span class="option-avatar">${ic('cloud_sync', 's18')}</span>افزودن سابسکریپشن</button>
        <button type="button" class="option-row" data-act="addFromClipboard"><span class="option-avatar">${ic('content_paste', 's18')}</span>افزودن از کلیپ‌بورد</button>
        <button type="button" class="option-row" data-act="addFromFile"><span class="option-avatar">${ic('description', 's18')}</span>افزودن از فایل متنی</button>
        <button type="button" class="option-row" data-act="openManual"><span class="option-avatar">${ic('edit', 's18')}</span>افزودن دستی کانفیگ</button>
      </div>
    </div></div>`;
  }
  if (m.type === 'addSub') {
    const f = form('addSub', { name: '', url: '' });
    return `<div class="overlay" data-act="overlayClick"><div class="modal">
      ${modalHead('cloud_sync', 'افزودن سابسکریپشن', 'نام و آدرس ساب را وارد کنید')}
      <form data-form="addSub" class="modal-body">
        <div class="field"><label for="addSubName">نام</label><input class="input" id="addSubName" data-form="addSub" data-field="name" value="${esc(f.name)}" placeholder="مثلاً ساب شخصی" autocomplete="off"></div>
        <div class="field"><label for="addSubUrl">آدرس سابسکریپشن (URL)</label><input class="input ltr" id="addSubUrl" data-form="addSub" data-field="url" value="${esc(f.url)}" placeholder="https://..." autocomplete="off"></div>
        <div class="modal-actions"><button type="button" class="btn btn-ghost" data-act="closeModal">انصراف</button><button type="submit" class="btn btn-primary">افزودن</button></div>
      </form>
    </div></div>`;
  }
  if (m.type === 'editSub') {
    const f = form('editSub', { oldName: '', name: '', url: '' });
    return `<div class="overlay" data-act="overlayClick"><div class="modal">
      ${modalHead('edit', 'ویرایش ساب', f.oldName)}
      <form data-form="editSub" class="modal-body">
        <div class="field"><label for="editSubName">نام</label><input class="input" id="editSubName" data-form="editSub" data-field="name" value="${esc(f.name)}" autocomplete="off"></div>
        <div class="field"><label for="editSubUrl">آدرس سابسکریپشن (URL)</label><input class="input ltr" id="editSubUrl" data-form="editSub" data-field="url" value="${esc(f.url)}" autocomplete="off"></div>
        <div class="modal-actions"><button type="button" class="btn btn-ghost" data-act="closeModal">انصراف</button><button type="submit" class="btn btn-primary">ذخیره</button></div>
      </form>
    </div></div>`;
  }
  if (m.type === 'manual') {
    const f = form('manual', {});
    const protocols = ['vless', 'vmess', 'trojan', 'ss', 'socks', 'http'];
    const networks = ['tcp', 'ws', 'grpc', 'httpupgrade', 'h2'];
    const tlsModes = ['none', 'tls'];
    const credLabel = ['vless', 'vmess'].includes(f.protocol) ? 'UUID' : ['trojan', 'ss'].includes(f.protocol) ? 'رمز / Password' : 'نام کاربری / رمز';
    const sel = (id, field, options, val) => `<select class="select" id="${id}" data-form="manual" data-field="${field}">${options.map((o) => `<option value="${o}" ${o === val ? 'selected' : ''}>${o}</option>`).join('')}</select>`;
    return `<div class="overlay" data-act="overlayClick"><div class="modal wide">
      ${modalHead('edit', 'افزودن دستی کانفیگ', 'فیلدهای اصلی را پر کنید؛ جزئیات انتقال و TLS اختیاری است')}
      <form data-form="manual" class="modal-body">
        <div class="form-grid">
          <div class="field"><label for="mProto">پروتکل</label>${sel('mProto', 'protocol', protocols, f.protocol)}</div>
          <div class="field"><label for="mName">نام کانفیگ</label><input class="input" id="mName" data-form="manual" data-field="name" value="${esc(f.name)}" placeholder="اختیاری"></div>
          <div class="field"><label for="mAddr">آدرس</label><input class="input ltr" id="mAddr" data-form="manual" data-field="address" value="${esc(f.address)}" placeholder="example.com"></div>
          <div class="field"><label for="mPort">پورت</label><input class="input ltr" id="mPort" data-form="manual" data-field="port" inputmode="numeric" maxlength="5" value="${esc(f.port)}"></div>
          <div class="field full"><label for="mCred">${credLabel}</label><input class="input ltr" id="mCred" data-form="manual" data-field="credential" value="${esc(f.credential)}"></div>
          <div class="field"><label for="mSec">Security / Method</label><input class="input ltr" id="mSec" data-form="manual" data-field="security" value="${esc(f.security)}" placeholder="auto / none / aes-256-gcm"></div>
          <div class="field"><label for="mNet">شبکه</label>${sel('mNet', 'network', networks, f.network)}</div>
          <div class="field"><label for="mTls">TLS</label>${sel('mTls', 'tls', tlsModes, f.tls)}</div>
          <div class="field"><label for="mSni">SNI</label><input class="input ltr" id="mSni" data-form="manual" data-field="sni" value="${esc(f.sni)}"></div>
          <div class="field"><label for="mHost">Host</label><input class="input ltr" id="mHost" data-form="manual" data-field="host" value="${esc(f.host)}"></div>
          <div class="field"><label for="mPath">Path</label><input class="input ltr" id="mPath" data-form="manual" data-field="path" value="${esc(f.path)}"></div>
        </div>
        <div class="modal-actions"><button type="button" class="btn btn-ghost" data-act="closeModal">انصراف</button><button type="submit" class="btn btn-primary">ذخیره</button></div>
      </form>
    </div></div>`;
  }
  if (m.type === 'shareProfile') {
    return `<div class="overlay" data-act="overlayClick"><div class="modal">
      ${modalHead('share', 'اشتراک‌گذاری', m.name || '')}
      ${m.link === null ? `<div class="empty-state" style="padding:30px"><span class="spinner"></span></div>`
        : m.link ? `<div class="modal-body">
            <div class="qr-box">${m.qr ? `<img src="${m.qr}" alt="QR">` : '<span class="spinner"></span>'}</div>
            <div class="link-box">${esc(m.link)}</div>
          </div>
          <div class="modal-actions"><button type="button" class="btn btn-primary" data-act="copyLink" data-link="${esc(m.link)}">${ic('content_paste', 's18')}کپی لینک</button><button type="button" class="btn btn-ghost" data-act="closeModal">بستن</button></div>`
        : `<div class="modal-body"><div class="hint">لینک این کانفیگ قابل ساخت نیست.</div></div><div class="modal-actions"><button type="button" class="btn btn-ghost" data-act="closeModal">بستن</button></div>`}
    </div></div>`;
  }
  if (m.type === 'qrSub') {
    return `<div class="overlay" data-act="overlayClick"><div class="modal">
      ${modalHead('qr_code', m.name || 'نمایش QR ساب')}
      <div class="modal-body">
        <div class="qr-box">${m.qr ? `<img src="${m.qr}" alt="QR">` : '<span class="spinner"></span>'}</div>
        <div class="link-box">${esc(m.url || '')}</div>
      </div>
      <div class="modal-actions">
        <button type="button" class="btn btn-primary" data-act="copyLink" data-link="${esc(m.url || '')}">${ic('content_paste', 's18')}کپی لینک</button>
        <button type="button" class="btn btn-ghost" data-act="closeModal">بستن</button>
      </div>
    </div></div>`;
  }
  if (m.type === 'deleteSub') {
    return `<div class="overlay" data-act="overlayClick"><div class="modal">
      ${modalHead('delete', 'حذف سابسکریپشن', m.name)}
      <p class="modal-text">«${esc(m.name)}» و همهٔ کانفیگ‌های آن حذف شود؟</p>
      <div class="modal-actions"><button type="button" class="btn btn-ghost" data-act="closeModal">انصراف</button><button type="button" class="btn btn-danger" data-act="deleteSubConfirm" data-name="${esc(m.name)}">حذف</button></div>
    </div></div>`;
  }
  if (m.type === 'logs') {
    const logs = state.logs || [];
    return `<div class="overlay" data-act="overlayClick"><div class="modal wide">
      ${modalHead('terminal', 'نمایش گزارش', 'گزارش هسته و برنامه')}
      <div class="log-box">${logs.length ? esc(logs.join('\n')) : 'گزارشی موجود نیست'}</div>
      <div class="modal-actions"><button type="button" class="btn btn-ghost" data-act="closeModal">انصراف</button></div>
    </div></div>`;
  }
  return '';
}

/* ------------------------------------------------------------------- render */

function currentScreenHtml() {
  if (ui.app === 'fox') return renderFoxScreen();
  let content = '';
  if (ui.aralTab === 0) content = renderAralHome();
  else if (ui.aralTab === 1) content = renderAralConfigs();
  else if (ui.aralTab === 2) content = renderAralUsage();
  else content = renderAralSettings();
  return `${topbarHtml(ui.aralTab === 0 ? 'خانه' : ui.aralTab === 1 ? 'کانفیگ‌ها' : ui.aralTab === 2 ? 'مصرف داده' : 'تنظیمات', aralSubtitle())}
    <div class="content"><div class="content-inner">${content}</div></div>`;
}

function render() {
  const root = document.getElementById('root');
  if (!root || !state) return;
  const active = document.activeElement;
  const activeId = active && active.id ? active.id : null;
  const selStart = active && typeof active.selectionStart === 'number' ? active.selectionStart : null;
  const selEnd = active && typeof active.selectionEnd === 'number' ? active.selectionEnd : null;
  const oldContent = root.querySelector('.content');
  const oldScroll = oldContent ? oldContent.scrollTop : 0;
  const oldModal = root.querySelector('.modal');
  const oldModalScroll = oldModal ? oldModal.scrollTop : 0;
  const html = `<div class="shell">${sidebarHtml()}<main class="main">${currentScreenHtml()}</main></div>${ui.app === 'fox' ? renderFoxModal() : ''}${renderAralModal(ui.modal)}${ui.app === 'fox' ? renderLoginModal() : ''}`;
  root.innerHTML = html;
  const newContent = root.querySelector('.content');
  if (newContent) newContent.scrollTop = ui.resetScroll ? 0 : oldScroll;
  ui.resetScroll = false;
  const newModal = root.querySelector('.modal');
  if (newModal && oldModalScroll) newModal.scrollTop = oldModalScroll;
  if (activeId) {
    const el = document.getElementById(activeId);
    if (el && (el.tagName === 'INPUT' || el.tagName === 'TEXTAREA' || el.tagName === 'SELECT')) {
      try {
        el.focus({ preventScroll: true });
        if (selStart != null && typeof el.setSelectionRange === 'function') el.setSelectionRange(selStart, selEnd);
      } catch (_) { /* ignore */ }
    }
  }
}

function updateTickDom(tick) {
  if (!state) return;
  state.timerSeconds = tick.timerSeconds;
  state.upSpeed = tick.upSpeed;
  state.downSpeed = tick.downSpeed;
  state.speedHistory = tick.speedHistory || [];
  if (tick.usage) state.usage = tick.usage;
  document.querySelectorAll('[data-tick]').forEach((el) => {
    const k = el.dataset.tick;
    if (k === 'down') el.textContent = fmtSpeed(tick.downSpeed);
    else if (k === 'up') el.textContent = fmtSpeed(tick.upSpeed);
    else if (k === 'down-graph' || k === 'up-graph') el.textContent = fmtSpeed(k === 'down-graph' ? tick.downSpeed : tick.upSpeed);
    else if (k === 'timer') el.textContent = fmtDur(tick.timerSeconds);
  });
  drawGraph();
}

/* ------------------------------------------------------------ ARAL actions */

function localToast(text) {
  if (!text) return;
  const box = document.getElementById('toasts');
  if (!box) return;
  const el = document.createElement('div');
  el.className = 'toast';
  el.textContent = text;
  box.appendChild(el);
  while (box.children.length > 3) box.removeChild(box.firstElementChild);
  setTimeout(() => { el.classList.add('out'); setTimeout(() => el.remove(), 280); }, 2800);
}

const aralActions = {
  toggleTheme: () => api.action('toggleTheme'),
  toggleConnect: () => { if (state.connState === 'DISCONNECTED') api.action('connect'); else api.action('disconnect'); },
  fastest: () => { if (state.fastestRunning) api.action('cancelPing'); else api.action('autoSelectFastest'); },
  selectProfile: (el) => { if (el.dataset.id) api.action('selectProfile', el.dataset.id); },
  pingAll: () => { if (state.pingAllRunning || state.pingingSubName) api.action('cancelPing'); else api.action('pingAll'); },
  openMenu: (el) => { const k = el.dataset.menu; ui.menu = ui.menu === k ? null : k; render(); },
  syncAll: () => { ui.menu = null; api.action('syncSubscriptions'); render(); },
  syncPublic: () => api.action('syncPublicSub', false),
  openAddOptions: () => { ui.modal = { type: 'addOptions' }; ui.menu = null; render(); },
  openAddSub: () => { ui.forms.addSub = { name: '', url: '' }; ui.modal = { type: 'addSub' }; ui.menu = null; render(); setTimeout(() => document.getElementById('addSubName')?.focus(), 30); },
  addFromClipboard: async () => {
    ui.modal = null; render();
    let text = '';
    try { text = await api.action('readClipboard'); } catch (_) { text = ''; }
    if (!text || !String(text).trim()) { localToast('کلیپ‌بورد خالی است'); return; }
    await api.action('addManualLinks', text);
  },
  addFromFile: () => { ui.modal = null; render(); document.getElementById('filePicker')?.click(); },
  openManual: () => {
    ui.forms.manual = { protocol: 'vless', name: '', address: '', port: '443', credential: '', security: '', network: 'tcp', tls: 'none', sni: '', host: '', path: '' };
    ui.modal = { type: 'manual' }; ui.menu = null; render();
    setTimeout(() => document.getElementById('mAddr')?.focus(), 30);
  },
  closeModal: () => { ui.modal = null; render(); },
  overlayClick: (el, e) => { if (e.target === el) { ui.modal = null; render(); } },
  toggleGroup: (el) => {
    const id = el.dataset.id;
    ui.expandedGroups = ui.expandedGroups.includes(id) ? ui.expandedGroups.filter((x) => x !== id) : ui.expandedGroups.concat(id);
    render();
  },
  syncGroup: (el) => { ui.menu = null; const name = el.dataset.name; if (el.dataset.public === '1') api.action('syncPublicSub', false); else api.action('syncSubscription', name); },
  pingGroup: (el) => {
    const name = el.dataset.name;
    if (state.pingingSubName === name) api.action('cancelPing'); else api.action('pingSubscription', name);
  },
  pingProfile: (el) => { if (el.dataset.id) api.action('pingProfile', el.dataset.id); },
  deleteProfile: (el) => { if (el.dataset.id) api.action('deleteProfile', el.dataset.id); },
  shareProfile: async (el) => {
    const p = (state.profiles || []).find((x) => x.id === el.dataset.id);
    if (!p) return;
    ui.modal = { type: 'shareProfile', profileId: p.id, name: p.name, link: null, qr: null };
    render();
    let link = null;
    try { link = await api.action('profileShareLink', p.id); } catch (_) { link = null; }
    if (!ui.modal || ui.modal.type !== 'shareProfile' || ui.modal.profileId !== p.id) return;
    ui.modal.link = link || '';
    render();
    if (link) {
      try {
        const qr = await api.action('qrDataUrl', link);
        if (ui.modal && ui.modal.type === 'shareProfile' && ui.modal.profileId === p.id) { ui.modal.qr = qr; render(); }
      } catch (_) { /* leave spinner-free */ }
    }
  },
  qrSub: async (el) => {
    ui.menu = null;
    const sub = (state.subs || []).find((s) => s.name === el.dataset.name) || { name: 'ساب عمومی', url: PUBLIC_SUB_URL };
    ui.modal = { type: 'qrSub', name: sub.name, url: sub.url, qr: null };
    render();
    try {
      const qr = await api.action('qrDataUrl', sub.url);
      if (ui.modal && ui.modal.type === 'qrSub') { ui.modal.qr = qr; render(); }
    } catch (_) { /* ignore */ }
  },
  shareSub: async (el) => {
    ui.menu = null; render();
    const sub = (state.subs || []).find((s) => s.name === el.dataset.name);
    if (!sub) return;
    await api.action('copyText', `${sub.name}\n${sub.url}`);
    localToast('لینک ساب کپی شد');
  },
  downloadSub: (el) => { ui.menu = null; render(); api.action('downloadSubFile', el.dataset.name); },
  toggleGroupSort: (el) => { ui.menu = null; render(); api.action('toggleGroupSort', el.dataset.key); },
  editSub: (el) => {
    ui.menu = null;
    const sub = (state.subs || []).find((s) => s.name === el.dataset.name);
    if (!sub) return;
    ui.forms.editSub = { oldName: sub.name, name: sub.name, url: sub.url };
    ui.modal = { type: 'editSub' }; render();
    setTimeout(() => document.getElementById('editSubName')?.focus(), 30);
  },
  pinSub: (el) => { ui.menu = null; render(); api.action('togglePinSubscription', el.dataset.name); },
  askDeleteSub: (el) => { ui.menu = null; ui.modal = { type: 'deleteSub', name: el.dataset.name }; render(); },
  deleteSubConfirm: (el) => { ui.modal = null; render(); api.action('deleteSubscription', el.dataset.name); },
  copyLink: async (el) => { await api.action('copyText', el.dataset.link || ''); localToast('کپی شد'); },
  setUsageRange: (el) => { ui.usageRange = Number(el.dataset.range); render(); animateUsageChart(usageBuckets(state.usage || [], ui.usageRange).buckets); },
  saveSettings: async () => {
    const port = document.getElementById('setSocksPort')?.value || '';
    const url = document.getElementById('setTestUrl')?.value || '';
    const dns = document.getElementById('setRemoteDns')?.value || '';
    await api.action('saveConnectionSettings', port, url, dns);
    delete ui.models.socksPort; delete ui.models.testUrl; delete ui.models.remoteDns;
    render();
  },
  setAutoConnect: () => api.action('setAutoConnect', !state.settings.autoConnect),
  setBypassLan: () => api.action('setBypassLan', !state.settings.bypassLan),
  setAutoSyncSubs: () => api.action('setAutoSyncSubs', !state.settings.autoSyncSubs),
  setApplySystemProxy: () => api.action('setApplySystemProxy', !state.settings.applySystemProxy),
  openLogs: () => { ui.modal = { type: 'logs' }; render(); },
  startSitePing: () => { if (state.sitePingRunning) api.action('cancelPing'); else api.action('pingSites'); },
  openUrl: (el) => api.action('openUrl', el.dataset.url),
};

const formSubmits = {
  addSub: () => {
    const f = ui.forms.addSub || { name: '', url: '' };
    ui.modal = null;
    api.action('addSubscription', f.name, f.url);
    render();
  },
  editSub: () => {
    const f = ui.forms.editSub || {};
    ui.modal = null;
    api.action('updateSubscription', f.oldName, f.name, f.url);
    render();
  },
  manual: () => {
    const f = ui.forms.manual || {};
    const address = String(f.address || '').trim();
    const port = parseInt(f.port, 10);
    if (!address || !Number.isFinite(port) || port < 1 || port > 65535) { localToast('آدرس یا پورت معتبر نیست'); return; }
    const protocol = f.protocol || 'vless';
    const credential = String(f.credential || '').trim();
    const id = Array.from({ length: 32 }, () => '0123456789abcdef'[Math.floor(Math.random() * 16)]).join('');
    const security = String(f.security || '').trim() || (protocol === 'vmess' ? 'auto' : protocol === 'vless' ? 'none' : protocol === 'ss' ? 'aes-256-gcm' : '');
    const profile = {
      id, name: String(f.name || '').trim() || `${protocol}-${address}`, protocol, address, port,
      uuid: ['vless', 'vmess', 'socks', 'http'].includes(protocol) ? credential : '',
      password: ['trojan', 'ss', 'socks', 'http'].includes(protocol) ? credential : '',
      security, network: f.network || 'tcp', tls: f.tls || 'none', sni: String(f.sni || '').trim(),
      host: String(f.host || '').trim(), path: String(f.path || '').trim(), source: 'manual', groupName: '',
      headerType: '', alpn: '', fingerprint: '', allowInsecure: false, serviceName: '', flow: '', pbk: '', sid: '', spiderX: '', alterId: 0, rawLink: null,
    };
    ui.modal = null;
    api.action('addManualProfile', profile);
    render();
  },
};

/* ----------------------------------------------------------- event binding */

function handleAction(el, e) {
  const act = el.dataset.act;
  if (!act) return false;
  if (!el.dataset.app && ['switchApp', 'nav'].includes(act)) { /* handled below */ }
  suppressDocClick = true;
  setTimeout(() => { suppressDocClick = false; }, 0);
  if (act === 'switchApp') {
    const target = el.dataset.app;
    if (target === ui.app) return true;
    ui.app = target; ui.menu = null; ui.resetScroll = true; suppressDocClick = true;
    render(); afterRender();
    if (target === 'fox') api.action('foxRefresh').catch(() => {});
    return true;
  }
  if (act === 'nav') {
    const tab = Number(el.dataset.tab);
    ui.menu = null; ui.resetScroll = true;
    if (el.dataset.app === 'fox') { ui.app = 'fox'; ui.foxTab = tab; } else { ui.app = 'aral'; ui.aralTab = tab; }
    render(); afterRender();
    if (ui.app === 'fox' && tab === 1) api.action('foxRefresh').catch(() => {});
    return true;
  }
  if (el.dataset.stop === '1') { /* noop */ }
  const fn = (ui.app === 'fox' ? foxActions[act] : null) || aralActions[act] || foxActions[act] || loginActions[act];
  if (fn) {
    const r = fn(el, e);
    if (r && typeof r.then === 'function') r.catch(() => {});
    return true;
  }
  return false;
}

function bindEvents() {
  const root = document.getElementById('root');
  root.addEventListener('click', (e) => {
    const el = e.target.closest('[data-act]');
    if (!el || !root.contains(el)) return;
    const act = el.dataset.act;
    if (act === 'overlayClick') {
      if (e.target === el) {
        if (ui.login) { loginActions.loginClose(); } else if (ui.modal) { ui.modal = null; render(); }
      }
      return;
    }
    if (handleAction(el, e)) e.preventDefault();
  });
  root.addEventListener('input', (e) => {
    const el = e.target;
    if (!el || !el.dataset) return;
    if (el.dataset.loginField) { if (ui.login) ui.login[el.dataset.loginField] = el.value; return; }
    if (el.dataset.form && el.dataset.field) {
      const f = form(el.dataset.form, {});
      let v = el.value;
      if (el.dataset.form === 'manual' && el.dataset.field === 'port') v = v.replace(/[^0-9]/g, '').slice(0, 5);
      f[el.dataset.field] = v;
      return;
    }
    const model = el.dataset.model;
    if (!model) return;
    if (model === 'foxQuery') { ui.foxQuery = el.value; render(); return; }
    if (model === 'foxMtu') { ui.mtuText = el.value.replace(/[^0-9]/g, '').slice(0, 4); if (el.value !== ui.mtuText) el.value = ui.mtuText; return; }
    if (model === 'foxDns') { ui.dnsText = el.value; return; }
    if (model === 'socksPort') { ui.models.socksPort = el.value.replace(/[^0-9]/g, '').slice(0, 5); if (el.value !== ui.models.socksPort) el.value = ui.models.socksPort; return; }
    ui.models[model] = el.value;
  });
  root.addEventListener('change', (e) => {
    const el = e.target;
    if (!el || !el.dataset) return;
    if (el.tagName === 'SELECT' && el.dataset.form && el.dataset.field) {
      const f = form(el.dataset.form, {});
      f[el.dataset.field] = el.value;
      render();
    }
  });
  root.addEventListener('submit', (e) => {
    e.preventDefault();
    const name = e.target.dataset.form;
    if (name && formSubmits[name]) formSubmits[name]();
  });
  document.addEventListener('click', (e) => {
    if (suppressDocClick || !ui.menu) return;
    const path = typeof e.composedPath === 'function' ? e.composedPath() : [];
    const inMenu = path.some((n) => n && n.nodeType === 1 && (n.hasAttribute('data-menu-root') || n.classList?.contains('menu')));
    if (!inMenu) { ui.menu = null; render(); }
  }, true);
  document.addEventListener('keydown', (e) => {
    if (e.key !== 'Escape') return;
    if (ui.login) { loginActions.loginClose(); return; }
    if (ui.modal) { ui.modal = null; render(); return; }
    if (ui.menu) { ui.menu = null; render(); }
  });
  const fp = document.getElementById('filePicker');
  if (fp) {
    fp.addEventListener('change', async () => {
      const file = fp.files && fp.files[0];
      fp.value = '';
      if (!file) return;
      try {
        const text = await file.text();
        if (text && text.trim()) await api.action('addManualLinks', text);
        else localToast('فایل خالی است');
      } catch (_) { localToast('خواندن فایل ناموفق بود'); }
    });
  }
  const wb = (id, fn) => { const b = document.getElementById(id); if (b) b.addEventListener('click', fn); };
  if (api.isDesktop !== false) {
    wb('winMin', () => api.minimize && api.minimize());
    wb('winMax', () => api.maximize && api.maximize());
    wb('winClose', () => api.close && api.close());
  } else {
    document.body.classList.add('web-preview');
  }
}
