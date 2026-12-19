'use strict';

/* ==========================================================================
   Browser preview mock for window.aral.
   This file is only used when the renderer is opened in a normal browser
   (npm run web). Inside Electron the preload script defines window.aral and
   this file does nothing.
   ========================================================================== */

(function () {
  if (window.aral) return;
  document.body.classList.add('web-preview');

  const DAY = 86400000;
  const GB = 1073741824;
  const PUBLIC_NAME = 'ساب عمومی';
  const PUBLIC_URL = 'https://raw.githubusercontent.com/Aral-Dev/Aral-config-free/main/Free%20Config';
  const ADS_RULE = 'geosite:category-ads-all';
  const SITE_NAMES = ['Google', 'Cloudflare', 'YouTube', 'Gemini', 'Apple', 'Samsung'];

  const stateListeners = [];
  const tickListeners = [];
  const toastListeners = [];
  const emitState = () => { stateListeners.forEach((cb) => { try { cb(state); } catch (e) { console.error(e); } }); };
  const emitTick = () => { tickListeners.forEach((cb) => { try { cb(tickPayload()); } catch (e) { console.error(e); } }); };
  const emitToast = (text) => { toastListeners.forEach((cb) => { try { cb(String(text)); } catch (e) { console.error(e); } }); };
  const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

  let seed = 20261219;
  function rnd() { seed = (seed * 1664525 + 1013904223) % 4294967296; return seed / 4294967296; }
  function rint(a, b) { return a + Math.floor(rnd() * (b - a + 1)); }

  function pad2(n) { return String(n).padStart(2, '0'); }
  function dayKey(d) { return `${d.getFullYear()}-${pad2(d.getMonth() + 1)}-${pad2(d.getDate())}`; }
  function addDays(d, n) { const x = new Date(d.getFullYear(), d.getMonth(), d.getDate()); x.setDate(x.getDate() + n); return x; }

  const now = Date.now();
  const today = new Date();

  // ------------------------------------------------------------------ data
  const usage = [];
  for (let back = 45; back >= 0; back--) {
    const d = addDays(today, -back);
    const heavy = back % 7 === 0 || back % 7 === 1;
    const down = heavy ? rint(120, 620) * 1048576 : rint(8, 90) * 1048576;
    const up = Math.round(down * (0.04 + rnd() * 0.08));
    usage.push({ date: dayKey(d), up, down });
  }

  function mkProfile(id, name, protocol, address, port, source, groupName, extra) {
    return Object.assign({
      id, name, protocol, address, port, source, groupName,
      uuid: '11111111-2222-3333-4444-' + id.padEnd(12, '0').slice(0, 12),
      password: '', security: protocol === 'ss' ? 'aes-256-gcm' : protocol === 'vmess' ? 'auto' : 'none',
      network: 'tcp', tls: protocol === 'vless' || protocol === 'trojan' ? 'tls' : 'none',
      sni: '', host: '', path: '', headerType: '', alpn: '', fingerprint: '', allowInsecure: false,
      serviceName: '', flow: '', pbk: '', sid: '', spiderX: '', alterId: 0, rawLink: null,
    }, extra || {});
  }

  const publicProfiles = [
    mkProfile('p1', 'ARAL | آلمان ۱', 'vless', 'de1.aral.example', 443, 'sub', PUBLIC_NAME, { sni: 'de1.aral.example' }),
    mkProfile('p2', 'ARAL | هلند ۱', 'vless', 'nl1.aral.example', 443, 'sub', PUBLIC_NAME, { sni: 'nl1.aral.example' }),
    mkProfile('p3', 'ARAL | فنلاند ۱', 'vless', 'fi1.aral.example', 8443, 'sub', PUBLIC_NAME, { network: 'ws', path: '/aral' }),
    mkProfile('p4', 'ARAL | فرانسه ۱', 'trojan', 'fr1.aral.example', 443, 'sub', PUBLIC_NAME),
    mkProfile('p5', 'ARAL | آمریکا ۱', 'vmess', 'us1.aral.example', 8080, 'sub', PUBLIC_NAME),
    mkProfile('p6', 'ARAL | انگلیس ۱', 'vless', 'gb1.aral.example', 443, 'sub', PUBLIC_NAME),
    mkProfile('p7', 'ARAL | ترکیه ۱', 'vless', 'tr1.aral.example', 443, 'sub', PUBLIC_NAME),
    mkProfile('p8', 'ARAL | امارات ۱', 'ss', 'ae1.aral.example', 9000, 'sub', PUBLIC_NAME),
    mkProfile('p9', 'ARAL | ژاپن ۱', 'vless', 'jp1.aral.example', 443, 'sub', PUBLIC_NAME),
    mkProfile('p10', 'ARAL | سنگاپور ۱', 'trojan', 'sg1.aral.example', 443, 'sub', PUBLIC_NAME),
  ];
  const userProfiles = [
    mkProfile('u1', 'ساب شخصی | آلمان', 'vless', 'de.aral.example', 443, 'sub', 'ساب شخصی'),
    mkProfile('u2', 'ساب شخصی | اتریش', 'vless', 'at.aral.example', 443, 'sub', 'ساب شخصی'),
    mkProfile('u3', 'ساب شخصی | سوئد', 'trojan', 'se.aral.example', 443, 'sub', 'ساب شخصی'),
  ];
  const manualProfiles = [
    mkProfile('m1', 'کانفیگ دستی من', 'vless', 'my.aral.example', 443, 'manual', '', { sni: 'my.aral.example' }),
    mkProfile('m2', 'سرور تست', 'vmess', 'test.aral.example', 2086, 'manual', ''),
  ];

  const countryCodes = {
    'de1.aral.example': 'DE', 'nl1.aral.example': 'NL', 'fi1.aral.example': 'FI', 'fr1.aral.example': 'FR',
    'us1.aral.example': 'US', 'gb1.aral.example': 'GB', 'tr1.aral.example': 'TR', 'ae1.aral.example': 'AE',
    'jp1.aral.example': 'JP', 'sg1.aral.example': 'SG', 'de.aral.example': 'DE', 'at.aral.example': 'AT',
    'se.aral.example': 'SE', 'my.aral.example': 'DE', 'test.aral.example': 'NL',
  };

  const pings = {
    p1: 86, p2: 124, p3: 168, p4: 212, p5: 312, p6: 244, p7: 98, p8: 188, p9: 476, p10: 512,
    u1: 142, u2: 176, u3: 158, m1: 74, m2: -1,
  };

  function foxLocations() {
    const raw = [
      ['REC', 'Recommended', 'Auto', 'edge.fox.example:443', true],
      ['DE', 'Germany', 'Frankfurt', 'de.fox.example:443'],
      ['NL', 'Netherlands', 'Amsterdam', 'nl.fox.example:443'],
      ['FR', 'France', 'Paris', 'fr.fox.example:443'],
      ['GB', 'United Kingdom', 'London', 'gb.fox.example:443'],
      ['US', 'United States', 'New York', 'us-ny.fox.example:443'],
      ['US', 'United States', 'Los Angeles', 'us-la.fox.example:443'],
      ['CA', 'Canada', 'Toronto', 'ca.fox.example:443'],
      ['FI', 'Finland', 'Helsinki', 'fi.fox.example:443'],
      ['SE', 'Sweden', 'Stockholm', 'se.fox.example:443'],
      ['AT', 'Austria', 'Vienna', 'at.fox.example:443'],
      ['CH', 'Switzerland', 'Zurich', 'ch.fox.example:443'],
      ['TR', 'Turkey', 'Istanbul', 'tr.fox.example:443'],
      ['AE', 'United Arab Emirates', 'Dubai', 'ae.fox.example:443'],
      ['JP', 'Japan', 'Tokyo', 'jp.fox.example:443'],
      ['SG', 'Singapore', 'Singapore', 'sg.fox.example:443'],
      ['IN', 'India', 'Mumbai', 'in.fox.example:443'],
      ['AU', 'Australia', 'Sydney', 'au.fox.example:443'],
      ['BR', 'Brazil', 'Sao Paulo', 'br.fox.example:443'],
      ['PL', 'Poland', 'Warsaw', 'pl.fox.example:443'],
    ];
    return raw.map((r, i) => {
      const ping = i === 0 ? 0 : (i % 9 === 0 ? 0 : rint(70, 480));
      return {
        code: r[0], name: r[1], city: r[2], server: r[3], recommended: !!r[4],
        pingMs: ping, pingError: ping === 0 && i !== 0 ? 'timeout' : '',
      };
    });
  }

  const fox = {
    starting: false, running: true, error: null, phase: 'off', message: '', code: '',
    accounts: [
      {
        id: 'acc1', email: 'ali@example.com', status: 'active', active: true, usedPercent: 34.4,
        hasPassword: true, enabled: true, reason: '',
        usage: { unlimited: false, limitBytes: 50 * GB, remainingBytes: 32.8 * GB, usedBytes: 17.2 * GB, usedPercent: 34.4, resetAt: '2027-01-01T00:00:00Z', checkedAt: new Date(now - 2 * 3600000).toISOString() },
      },
      {
        id: 'acc2', email: 'sara@example.com', status: 'inactive', active: false, usedPercent: 0,
        hasPassword: false, enabled: false, reason: 'غیرفعال',
        usage: null,
      },
    ],
    locations: foxLocations(),
    selectedCountry: 'DE', locationName: 'Germany',
    socksHost: '127.0.0.1', socksPort: 10810, socksUser: 'proxy1234', socksPass: 'secret',
    pinging: false, lastPingAt: now - 5 * 60000,
  };

  let foxConfig = {
    proxy: { transport: 'h2', ip_version: 'auto', listen: '127.0.0.1:10810', username: 'proxy1234', password: 'secret' },
    tun: { mtu: 0 },
    dns: { servers: [], fallback_to_system: true },
    routing: { enabled: true, block: [ADS_RULE], resolve_domains: false },
  };

  const state = {
    version: '2.9.0',
    platform: 'linux',
    settings: {
      socksPort: 10808, testUrl: 'https://www.gstatic.com/generate_204', autoConnect: false,
      remoteDns: '1.1.1.1', bypassLan: true, darkTheme: true, autoSyncSubs: true, applySystemProxy: false,
    },
    subs: [
      { name: 'ساب شخصی', url: 'https://example.com/sub/ali', upload: 1.2 * GB, download: 12.1 * GB, total: 50 * GB, expire: Math.floor((now + 18 * DAY) / 1000), pinned: true, groupName: 'ساب شخصی' },
      { name: 'ساب ذخیره', url: 'https://example.com/sub/backup', upload: 0, download: 0, total: 0, expire: Math.floor((now + 40 * DAY) / 1000), pinned: false, groupName: 'ساب ذخیره' },
    ],
    profiles: [...publicProfiles, ...userProfiles, ...manualProfiles],
    selectedId: 'p1',
    selectedProfile: null,
    connState: 'DISCONNECTED',
    timerSeconds: 0, upSpeed: 0, downSpeed: 0, speedHistory: [],
    pings,
    pingAllRunning: false, pingingSubName: '',
    pingProgress: { done: 0, total: 0 },
    sitePings: { Google: 52, Cloudflare: 88, YouTube: 142, Gemini: 97, Apple: 118, Samsung: -1 },
    sitePingRunning: false,
    fastestRunning: false,
    syncingSubs: false, syncingSubName: '', syncingPublic: false,
    sortedGroups: [],
    countryCodes,
    usage,
    fox,
    systemProxy: { applied: false, supported: true, hint: '', socksPort: null, httpPort: null },
    logs: [
      '[aral] preview mode: browser mock is active',
      '[xray] core started on 127.0.0.1:10808',
      '[fox] core started on 127.0.0.1:10820',
      '[sysproxy] system proxy support: gsettings',
    ],
    publicSubName: PUBLIC_NAME,
  };

  function foxProfile() {
    const loc = fox.locationName ? ` • ${fox.locationName}` : '';
    return { id: 'fox', name: `Fox${loc}`, protocol: 'fox', address: fox.socksHost, port: fox.socksPort, source: 'fox', groupName: 'Fox' };
  }
  function ensureSelected() {
    if (state.selectedId === 'fox') { state.selectedProfile = foxProfile(); return; }
    state.selectedProfile = state.profiles.find((p) => p.id === state.selectedId) || state.profiles[0] || null;
    if (state.selectedProfile) state.selectedId = state.selectedProfile.id;
  }
  function syncFoxProfileIfSelected() { if (state.selectedId === 'fox') ensureSelected(); }

  let tick = null;
  function tickPayload() {
    return {
      timerSeconds: state.timerSeconds, upSpeed: state.upSpeed, downSpeed: state.downSpeed,
      speedHistory: state.speedHistory.slice(), usage: state.usage,
    };
  }
  let sampleCounter = 0;
  function startTicker() {
    stopTicker();
    state.connState = 'CONNECTED';
    state.timerSeconds = 0;
    state.speedHistory = [];
    state.logs.push('[xray] connected to selected profile');
    tick = setInterval(() => {
      sampleCounter++;
      const base = 320 * 1024 + Math.abs(Math.sin(sampleCounter / 3)) * 2600 * 1024;
      const down = Math.round(base * (0.6 + rnd() * 0.75));
      const up = Math.round(down * (0.05 + rnd() * 0.1));
      state.timerSeconds++;
      state.downSpeed = down;
      state.upSpeed = up;
      state.speedHistory = state.speedHistory.concat([{ up, down }]).slice(-48);
      const last = state.usage[state.usage.length - 1];
      const k = dayKey(new Date());
      if (last && last.date === k) { last.down += down; last.up += up; } else { state.usage.push({ date: k, up, down }); }
      emitTick();
    }, 1000);
    emitState();
  }
  function stopTicker() {
    if (tick) { clearInterval(tick); tick = null; }
  }

  // --------------------------------------------------------- sign-in mock
  let signinSeq = 0;
  const signIns = new Map();

  function parseLinkLines(text) {
    return String(text || '').split(/\r?\n/).map((s) => s.trim()).filter((s) => /^(vless|vmess|trojan|ss|socks|http):\/\//i.test(s));
  }

  function makeQr(text) {
    const n = 21;
    let h = 2166136261;
    const s = String(text || 'aral');
    for (let i = 0; i < s.length; i++) { h ^= s.charCodeAt(i); h = (h * 16777619) >>> 0; }
    let rects = '';
    const isFinder = (x, y) => (x < 7 && y < 7) || (x >= n - 7 && y < 7) || (x < 7 && y >= n - 7);
    for (let y = 0; y < n; y++) {
      for (let x = 0; x < n; x++) {
        let on;
        if (isFinder(x, y)) {
          const fx = x < 7 ? x : x - (n - 7);
          const fy = y < 7 ? y : y - (n - 7);
          const ring = fx === 0 || fx === 6 || fy === 0 || fy === 6;
          const core = fx >= 2 && fx <= 4 && fy >= 2 && fy <= 4;
          on = ring || core;
        } else {
          h = (h * 1103515245 + 12345) >>> 0;
          on = ((h >>> 16) & 1) === 1;
        }
        if (on) rects += `<rect x="${x + 1}" y="${y + 1}" width="1" height="1"/>`;
      }
    }
    const svg = `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 ${n + 2} ${n + 2}" shape-rendering="crispEdges"><rect width="100%" height="100%" fill="#fff"/><g fill="#171310">${rects}</g></svg>`;
    return 'data:image/svg+xml;charset=utf-8,' + encodeURIComponent(svg);
  }

  function getPath(obj, path) {
    let cur = obj;
    for (const k of path) { if (cur == null || typeof cur !== 'object' || Array.isArray(cur)) return undefined; cur = cur[k]; }
    return cur;
  }
  function setPath(obj, path, value) {
    let cur = obj;
    for (let i = 0; i < path.length - 1; i++) {
      const k = path[i];
      if (cur[k] == null || typeof cur[k] !== 'object' || Array.isArray(cur[k])) cur[k] = {};
      cur = cur[k];
    }
    cur[path[path.length - 1]] = value;
  }

  // ------------------------------------------------------------- actions
  const actions = {
    toggleTheme() { state.settings.darkTheme = !state.settings.darkTheme; emitState(); },
    saveConnectionSettings(port, url, dns) {
      const p = parseInt(port, 10);
      state.settings.socksPort = Math.min(65535, Math.max(1024, Number.isFinite(p) ? p : 10808));
      state.settings.testUrl = String(url || '').trim() || 'https://www.gstatic.com/generate_204';
      state.settings.remoteDns = String(dns || '').trim() || '1.1.1.1';
      emitToast('ذخیره شد'); emitState();
    },
    setAutoConnect(v) { state.settings.autoConnect = !!v; emitState(); },
    setBypassLan(v) { state.settings.bypassLan = !!v; emitState(); },
    setAutoSyncSubs(v) { state.settings.autoSyncSubs = !!v; emitState(); },
    setApplySystemProxy(v) { state.settings.applySystemProxy = !!v; emitState(); },

    connect() {
      if (state.connState !== 'DISCONNECTED') return;
      ensureSelected();
      if (!state.selectedProfile) { emitToast('هیچ کانفیگی انتخاب نشده است'); return; }
      state.connState = 'CONNECTING';
      emitState();
      setTimeout(() => {
        if (state.connState !== 'CONNECTING') return;
        state.systemProxy = { applied: state.settings.applySystemProxy, supported: true, hint: '', socksPort: state.settings.socksPort, httpPort: state.settings.socksPort + 1 };
        startTicker();
      }, 900);
    },
    disconnect() {
      if (state.connState === 'DISCONNECTED' || state.connState === 'STOPPING') return;
      state.connState = 'STOPPING';
      emitState();
      setTimeout(() => {
        stopTicker();
        state.connState = 'DISCONNECTED';
        state.timerSeconds = 0; state.upSpeed = 0; state.downSpeed = 0; state.speedHistory = [];
        state.systemProxy = { applied: false, supported: true, hint: '', socksPort: null, httpPort: null };
        state.logs.push('[xray] disconnected');
        emitTick(); emitState();
      }, 450);
    },

    selectProfile(id) {
      if (id !== 'fox' && !state.profiles.some((p) => p.id === id)) return;
      state.selectedId = id; ensureSelected(); emitState();
    },
    toggleGroupSort(key) {
      state.sortedGroups = state.sortedGroups.includes(key) ? state.sortedGroups.filter((k) => k !== key) : state.sortedGroups.concat(key);
      emitState();
    },

    async pingProfile(id) {
      if (!state.profiles.some((p) => p.id === id)) return;
      state.pings[id] = -2; emitState();
      await sleep(550);
      state.pings[id] = rint(55, 420);
      emitState();
    },
    async pingAll() {
      if (state.pingAllRunning) return;
      state.pingAllRunning = true;
      state.pingProgress = { done: 0, total: state.profiles.length };
      state.profiles.forEach((p) => { state.pings[p.id] = -2; });
      emitState();
      for (const p of state.profiles) {
        await sleep(110);
        if (!state.pingAllRunning) break;
        state.pingProgress = { done: state.pingProgress.done + 1, total: state.pingProgress.total };
        state.pings[p.id] = rint(55, 420);
        emitState();
      }
      state.pingAllRunning = false;
      state.pingProgress = { done: 0, total: 0 };
      emitState();
    },
    async pingSubscription(name) {
      if (state.pingAllRunning || state.pingingSubName) return;
      const list = state.profiles.filter((p) => p.groupName === name);
      state.pingingSubName = name;
      state.pingProgress = { done: 0, total: list.length };
      list.forEach((p) => { state.pings[p.id] = -2; });
      emitState();
      for (const p of list) {
        await sleep(150);
        if (state.pingingSubName !== name) break;
        state.pingProgress = { done: state.pingProgress.done + 1, total: state.pingProgress.total };
        state.pings[p.id] = rint(55, 420);
        emitState();
      }
      state.pingingSubName = '';
      state.pingProgress = { done: 0, total: 0 };
      emitState();
    },
    cancelPing() {
      state.pingAllRunning = false;
      state.pingingSubName = '';
      state.fastestRunning = false;
      state.sitePingRunning = false;
      state.pingProgress = { done: 0, total: 0 };
      SITE_NAMES.forEach((n) => { if (state.sitePings[n] === -2) state.sitePings[n] = -1; });
      emitState();
    },
    async autoSelectFastest() {
      if (state.fastestRunning) return;
      state.fastestRunning = true;
      const ids = state.profiles.map((p) => p.id);
      ids.forEach((id) => { state.pings[id] = -2; });
      emitState();
      let best = null, bestMs = Infinity;
      for (const p of state.profiles) {
        await sleep(120);
        if (!state.fastestRunning) return;
        const ms = rint(55, 420);
        state.pings[p.id] = ms;
        if (ms < bestMs) { bestMs = ms; best = p; }
        emitState();
      }
      state.fastestRunning = false;
      if (best) {
        state.selectedId = best.id; ensureSelected();
        emitToast(`سریع‌ترین سرور انتخاب شد: ${best.name}`);
      }
      emitState();
    },
    async pingSites() {
      if (state.sitePingRunning) return;
      state.sitePingRunning = true;
      for (const n of SITE_NAMES) {
        if (!state.sitePingRunning) break;
        state.sitePings[n] = -2; emitState();
        await sleep(260);
        if (!state.sitePingRunning) break;
        state.sitePings[n] = rnd() > 0.85 ? -1 : rint(38, 260);
        emitState();
      }
      state.sitePingRunning = false;
      emitState();
    },

    async syncPublicSub(quiet) {
      if (state.syncingPublic) return;
      state.syncingPublic = true; emitState();
      await sleep(900);
      state.syncingPublic = false;
      if (!quiet) emitToast('ساب عمومی به‌روزرسانی شد');
      emitState();
    },
    async syncSubscription(name) {
      if (state.syncingSubs || state.syncingSubName) return;
      state.syncingSubName = name; emitState();
      await sleep(900);
      state.syncingSubName = '';
      emitToast('اشتراک به‌روزرسانی شد');
      emitState();
    },
    async syncSubscriptions() {
      if (state.syncingSubs) return;
      state.syncingSubs = true; emitState();
      await sleep(1100);
      state.syncingSubs = false;
      emitToast('همهٔ اشتراک‌ها به‌روزرسانی شدند');
      emitState();
    },
    addSubscription(name, url) {
      const n = String(name || '').trim() || 'اشتراک جدید';
      const u = String(url || '').trim();
      if (!/^https?:\/\//i.test(u)) { emitToast('آدرس سابسکریپشن معتبر نیست'); return; }
      if (state.subs.some((s) => s.name === n)) { emitToast('اشتراکی با این نام وجود دارد'); return; }
      state.subs.push({ name: n, url: u, upload: 0, download: 0, total: 0, expire: 0, pinned: false, groupName: n });
      const base = 'n' + Date.now();
      [['آلمان', 'DE', 'vless'], ['هلند', 'NL', 'trojan'], ['فرانسه', 'FR', 'vless']].forEach((x, i) => {
        const id = `${base}${i}`;
        state.profiles.push(mkProfile(id, `${n} | ${x[0]}`, x[2], `s${i + 1}.${base}.example`, 443, 'sub', n));
        state.countryCodes[`s${i + 1}.${base}.example`] = x[1];
        state.pings[id] = -1;
      });
      emitToast('سابسکریپشن اضافه شد');
      emitState();
    },
    updateSubscription(oldName, name, url) {
      const sub = state.subs.find((s) => s.name === oldName);
      if (!sub) return;
      const n = String(name || '').trim() || oldName;
      if (n !== oldName && state.subs.some((s) => s.name === n)) { emitToast('اشتراکی با این نام وجود دارد'); return; }
      const u = String(url || '').trim() || sub.url;
      if (!/^https?:\/\//i.test(u)) { emitToast('آدرس سابسکریپشن معتبر نیست'); return; }
      sub.name = n; sub.url = u; sub.groupName = n;
      state.profiles.forEach((p) => { if (p.source === 'sub' && p.groupName === oldName) p.groupName = n; });
      state.sortedGroups = state.sortedGroups.map((g) => (g === oldName ? n : g));
      emitToast('اشتراک ویرایش شد');
      emitState();
    },
    deleteSubscription(name) {
      const sub = state.subs.find((s) => s.name === name);
      if (!sub) return;
      state.subs = state.subs.filter((s) => s.name !== name);
      state.profiles = state.profiles.filter((p) => !(p.source === 'sub' && p.groupName === name));
      if (state.selectedProfile && state.selectedProfile.source === 'sub' && state.selectedProfile.groupName === name) {
        state.selectedId = null;
      }
      ensureSelected();
      emitToast('اشتراک حذف شد');
      emitState();
    },
    togglePinSubscription(name) {
      const sub = state.subs.find((s) => s.name === name);
      if (!sub) return;
      sub.pinned = !sub.pinned;
      emitState();
    },
    addManualProfile(profile) {
      if (!profile || !profile.id) return;
      profile.source = 'manual'; profile.groupName = '';
      state.profiles.push(profile);
      state.pings[profile.id] = -1;
      emitToast('کانفیگ اضافه شد');
      emitState();
    },
    addManualLinks(text) {
      const lines = parseLinkLines(text);
      if (!lines.length) { emitToast('لینک معتبری پیدا نشد'); return; }
      const base = 'l' + Date.now();
      lines.forEach((line, i) => {
        const m = /^(vless|vmess|trojan|ss|socks|http):\/\/([^@/?#:]+)/i.exec(line);
        const id = `${base}${i}`;
        const addr = m ? m[2] : 'server.example';
        const p = mkProfile(id, `کانفیگ ${state.profiles.length + 1}`, m ? m[1].toLowerCase() : 'vless', addr, 443, 'manual', '');
        p.rawLink = line;
        state.profiles.push(p);
        state.pings[id] = -1;
      });
      emitToast(`${lines.length} کانفیگ اضافه شد، 0 خطا`);
      emitState();
    },
    deleteProfile(id) {
      state.profiles = state.profiles.filter((p) => p.id !== id);
      delete state.pings[id];
      if (state.selectedId === id) { state.selectedId = null; ensureSelected(); }
      emitToast('حذف شد');
      emitState();
    },
    profileShareLink(id) {
      const p = state.profiles.find((x) => x.id === id);
      if (!p) return null;
      if (p.rawLink) return p.rawLink;
      const q = new URLSearchParams({ type: 'tcp', security: p.tls || 'none', sni: p.sni || p.address, path: p.path || '/' });
      if (p.uuid) q.set('id', p.uuid);
      return `${p.protocol}://${encodeURIComponent(p.id)}@${p.address}:${p.port}?${q.toString()}#${encodeURIComponent(p.name)}`;
    },
    qrDataUrl(text) { return makeQr(text); },
    subConfigsText(name) { return state.profiles.filter((p) => p.groupName === name).map((p) => actions.profileShareLink(p.id)).join('\n'); },
    async downloadSubFile(name) {
      const text = actions.subConfigsText(name);
      try {
        const blob = new Blob([text], { type: 'text/plain;charset=utf-8' });
        const a = document.createElement('a');
        a.href = URL.createObjectURL(blob);
        a.download = `${String(name || 'subscription').replace(/[\\/:*?"<>|]/g, '_')}.txt`;
        document.body.appendChild(a); a.click(); a.remove();
        setTimeout(() => URL.revokeObjectURL(a.href), 3000);
      } catch (_) { /* ignore */ }
      emitToast('فایل ذخیره شد');
      return true;
    },
    async copyText(text) {
      try { if (navigator.clipboard && navigator.clipboard.writeText) await navigator.clipboard.writeText(String(text || '')); } catch (_) { /* ignore */ }
      return true;
    },
    async readClipboard() {
      try { if (navigator.clipboard && navigator.clipboard.readText) { const t = await navigator.clipboard.readText(); if (t) return t; } } catch (_) { /* ignore */ }
      return 'vless://preview-id@de2.aral.example:443?type=tcp&security=tls&sni=de2.aral.example#Preview-Clipboard';
    },
    openUrl(url) { try { window.open(String(url), '_blank', 'noopener'); } catch (_) { /* ignore */ } },
    getLogs() { return state.logs.slice(-60); },

    // ------------------------------------------------------------------ FOX
    async foxRefresh() { emitState(); },
    async foxRetryStart() {
      fox.starting = true; fox.error = null; fox.running = false; emitState();
      await sleep(700);
      fox.starting = false; fox.running = true; fox.error = null;
      emitState();
    },
    async foxAutoPing() {
      if (fox.pinging || !fox.running || !fox.locations.length) return false;
      return actions.foxTestLocations(false);
    },
    async foxTestLocations(showErrors) {
      if (fox.pinging || !fox.running) return false;
      fox.pinging = true; emitState();
      await sleep(1000);
      fox.locations.forEach((l, i) => {
        if (l.recommended) { l.pingMs = 0; l.pingError = ''; return; }
        if (i % 8 === 0) { l.pingMs = 0; l.pingError = 'timeout'; }
        else { l.pingMs = rint(65, 480); l.pingError = ''; }
      });
      fox.lastPingAt = Date.now();
      fox.pinging = false;
      if (!showErrors) { /* silent */ }
      emitState();
      return true;
    },
    async foxSetLocation(code) {
      if (code) {
        const loc = fox.locations.find((l) => l.code.toLowerCase() === String(code).toLowerCase());
        fox.selectedCountry = code;
        fox.locationName = loc ? loc.name : code;
      } else {
        const loc = fox.locations.find((l) => l.recommended);
        fox.selectedCountry = '';
        fox.locationName = loc ? loc.name : 'Recommended';
      }
      syncFoxProfileIfSelected();
      emitToast('لوکیشن تغییر کرد');
      emitState();
    },
    async foxActivate(id) {
      fox.accounts.forEach((a) => { a.active = a.id === id; if (a.active) { a.status = 'active'; a.reason = ''; } else if (a.status === 'active') { a.status = 'inactive'; } });
      emitState();
    },
    async foxSetEnabled(id, enabled) {
      const a = fox.accounts.find((x) => x.id === id);
      if (!a) return;
      a.enabled = !!enabled;
      if (!a.enabled) { a.active = false; a.reason = 'غیرفعال'; a.status = 'inactive'; }
      else { a.reason = ''; if (!fox.accounts.some((x) => x.active)) { a.active = true; a.status = 'active'; } }
      emitState();
    },
    async foxRemoveAccount(id) {
      fox.accounts = fox.accounts.filter((a) => a.id !== id);
      emitToast('حساب حذف شد');
      emitState();
    },
    async foxRefreshAccount(id) {
      const a = fox.accounts.find((x) => x.id === id);
      if (!a) return;
      await sleep(700);
      if (!a.usage) {
        a.usage = { unlimited: false, limitBytes: 50 * GB, remainingBytes: 41.5 * GB, usedBytes: 8.5 * GB, usedPercent: 17, resetAt: '2027-01-01T00:00:00Z', checkedAt: new Date().toISOString() };
      } else {
        a.usage.checkedAt = new Date().toISOString();
      }
      emitToast('حساب به‌روزرسانی شد');
      emitState();
    },
    async foxRefreshQuotasIfStale() {
      const a = fox.accounts.find((x) => x.id === 'acc2' && !x.usage);
      if (a) {
        a.usage = { unlimited: true, limitBytes: 0, remainingBytes: 0, usedBytes: 0, usedPercent: 0, resetAt: '', checkedAt: new Date().toISOString() };
        emitState();
      }
    },
    async foxCoreConfig() { return JSON.parse(JSON.stringify(foxConfig)); },
    async foxSaveConfig(updates) {
      const cfg = JSON.parse(JSON.stringify(foxConfig));
      for (const u of updates || []) setPath(cfg, u.path, u.value);
      foxConfig = cfg;
      emitState();
      return { ok: true, config: JSON.parse(JSON.stringify(foxConfig)) };
    },
    async foxResetConfig() {
      foxConfig = {
        proxy: { transport: 'h2', ip_version: 'auto', listen: '127.0.0.1:10810', username: 'proxy1234', password: 'secret' },
        tun: { mtu: 0 },
        dns: { servers: [], fallback_to_system: true },
        routing: { enabled: true, block: [ADS_RULE], resolve_domains: false },
      };
      emitState();
      return true;
    },
    async foxLogs() {
      return [
        { id: 1, level: 'info', message: 'Fox core started (preview mock)' },
        { id: 2, level: 'info', message: 'Dashboard API listening on 127.0.0.1:10820' },
        { id: 3, level: 'info', message: 'Loaded 2 accounts from data dir' },
        { id: 4, level: 'warn', message: 'Location test: one server timed out' },
        { id: 5, level: 'info', message: 'Location list updated (20 locations)' },
        { id: 6, level: 'error', message: 'Preview mode: real Firefox sign-in is disabled' },
      ];
    },

    async foxSignIn(email, password) {
      const id = 'si' + (++signinSeq);
      const e = String(email || '').trim();
      const p = String(password || '');
      const rec = { id, email: e, polls: 0, step: 'working', passwordAccepted: true, doneAccount: null };
      signIns.set(id, rec);
      await sleep(600);
      if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(e)) {
        return { id, email: e, step: 'failed', error: 'ایمیل را درست وارد کنید.', errorCode: 'no_account', finished: true };
      }
      if (e.toLowerCase() === 'noacc@example.com') {
        return { id, email: e, step: 'failed', error: 'حسابی با این ایمیل در فایرفاکس وجود ندارد.', errorCode: 'no_account', finished: true };
      }
      if (p === 'wrong' || p.length < 4) {
        return { id, email: e, step: 'failed', error: 'رمز عبور اشتباه است.', errorCode: 'wrong_password', finished: true };
      }
      return { id, email: e, step: 'working', passwordAccepted: true, message: '', finished: false };
    },
    async foxStartSignInAgain(accountId) {
      const acc = fox.accounts.find((a) => a.id === accountId);
      const id = 'si' + (++signinSeq);
      const rec = { id, email: acc ? acc.email : '', polls: 0, step: 'working', passwordAccepted: true, accountId };
      signIns.set(id, rec);
      await sleep(500);
      if (!acc) return { id, step: 'failed', error: 'حساب پیدا نشد.', errorCode: 'no_account', finished: true };
      return { id, email: acc.email, step: 'working', passwordAccepted: true, finished: false };
    },
    async foxSignInState(id) {
      const rec = signIns.get(id);
      if (!rec) return { id, step: 'failed', error: 'ورود منقضی شد.', errorCode: 'timed_out', finished: true };
      if (rec.step === 'need_email_code' || rec.step === 'done' || rec.step === 'cancelled' || rec.step === 'failed') {
        return { id, email: rec.email, step: rec.step, finished: rec.step !== 'need_email_code', accountId: rec.doneAccount || '' };
      }
      rec.polls++;
      if (rec.polls >= 2) {
        rec.step = 'need_email_code';
        return { id, email: rec.email, step: 'need_email_code', finished: false, passwordAccepted: true };
      }
      return { id, email: rec.email, step: 'working', passwordAccepted: true, finished: false };
    },
    async foxAnswer(id, value) {
      const rec = signIns.get(id);
      await sleep(450);
      if (!rec) return { step: 'failed', error: 'ورود منقضی شد.', errorCode: 'timed_out', finished: true };
      const v = String(value || '').trim();
      if (rec.step === 'need_email_code' || rec.step === 'need_email_link') {
        if (v === '' || /^\d{4,8}$/.test(v)) {
          rec.step = 'done';
          let acc = fox.accounts.find((a) => a.email === rec.email);
          if (!acc) {
            const nid = 'acc' + (Date.now() % 100000);
            acc = {
              id: nid, email: rec.email, status: 'inactive', active: false, usedPercent: 0, hasPassword: true,
              enabled: true, reason: '',
              usage: { unlimited: false, limitBytes: 50 * GB, remainingBytes: 45 * GB, usedBytes: 5 * GB, usedPercent: 10, resetAt: '2027-02-01T00:00:00Z', checkedAt: new Date().toISOString() },
            };
            fox.accounts.push(acc);
          }
          rec.doneAccount = acc.id;
          emitState();
          return { id, email: rec.email, step: 'done', finished: true, accountId: acc.id };
        }
        return { id, email: rec.email, step: 'failed', error: 'کد تأیید نادرست است.', errorCode: 'wrong_code', finished: true };
      }
      rec.step = 'done';
      return { id, email: rec.email, step: 'done', finished: true, accountId: rec.doneAccount || '' };
    },
    async foxCancelSignIn(id) {
      const rec = signIns.get(id);
      if (rec && rec.step !== 'done') rec.step = 'cancelled';
      return true;
    },
    async foxSignInDone() {
      emitState();
      return true;
    },
    async foxBrowserLogin() {
      emitToast('در نسخهٔ وب پیش‌نمایش، پنجرهٔ ورود فایرفاکس باز نمی‌شود.');
      return { done: false };
    },
  };

  window.aral = {
    isDesktop: false,
    async getState() { ensureSelected(); return state; },
    async action(method, ...args) {
      const fn = actions[method];
      if (typeof fn !== 'function') throw new Error(`Unknown action: ${method}`);
      return fn.apply(actions, args);
    },
    onState(cb) { stateListeners.push(cb); },
    onTick(cb) { tickListeners.push(cb); },
    onToast(cb) { toastListeners.push(cb); },
    minimize() {}, maximize() {}, close() {},
  };

  ensureSelected();
})();
