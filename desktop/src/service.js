'use strict';

/**
 * ARAL VPN Desktop service: the single source of truth behind the window.
 * Mirrors the Android app's AralViewModel + FoxManager API, adapted for the
 * desktop (Xray runs as a child process on loopback SOCKS5/HTTP ports; the
 * system proxy is pointed at the SOCKS port; FOX runs its own core process).
 */

const fs = require('fs');
const path = require('path');
const dns = require('dns');
const { XrayCore, PING_TESTING, PING_FAIL, freePort, httpViaSocks } = require('./xray');
const { isProtocolSupported } = require('./xray-config');
const { FoxManager, FOX_ID, normalizeStateForRender, branded } = require('./fox');
const sysproxy = require('./sysproxy');
const { Store } = require('./store');
const {
  sleep, flagEmoji, b64Decode, newId,
} = require('./util');
const { parseSubscriptionBody, toShareLink } = require('./parser');

const PUBLIC_SUB_NAME = 'ساب عمومی';
const PUBLIC_SUB_URL = 'https://raw.githubusercontent.com/Aral-Dev/Aral-config-free/main/Free%20Config';
const PING_CONCURRENCY = 3;
const PING_SITES = [
  ['Google', 'https://www.gstatic.com/generate_204'],
  ['Cloudflare', 'https://www.cloudflare.com/cdn-cgi/trace'],
  ['YouTube', 'https://www.youtube.com/generate_204'],
  ['Gemini', 'https://gemini.google.com/'],
  ['Apple', 'https://captive.apple.com/hotspot-detect.html'],
  ['Samsung', 'https://www.samsung.com/'],
];

function parseUserInfo(header) {
  if (!header) return null;
  let up = 0, down = 0, total = 0, expire = 0, found = false;
  for (const part of String(header).split(/[;,]/)) {
    const eq = part.indexOf('=');
    if (eq < 0) continue;
    const key = part.slice(0, eq).trim().toLowerCase();
    const value = parseInt(part.slice(eq + 1).trim(), 10);
    if (!Number.isFinite(value)) continue;
    if (key === 'upload') { up = value; found = true; }
    else if (key === 'download') { down = value; found = true; }
    else if (key === 'total') { total = value; found = true; }
    else if (key === 'expire') { expire = value; found = true; }
  }
  return found ? { upload: up, download: down, total, expire } : null;
}

function publicSnapshot(p) {
  if (!p) return null;
  return { ...p };
}

class DesktopService {
  constructor({ dataDir, xrayBin, foxBin, version, onState = () => {}, onTick = () => {}, onToast = () => {}, openExternal = () => {}, saveFile = null, log = () => {} }) {
    this.dataDir = dataDir;
    this.version = version;
    this.onState = onState;
    this.onTick = onTick;
    this.onToast = onToast;
    this.openExternal = openExternal;
    this.saveFile = saveFile;
    this.store = new Store(dataDir);
    this.logs = [];
    const self = this;
    this.xray = new XrayCore({
      binPath: xrayBin,
      workDir: path.join(dataDir, 'xray'),
      log: (line) => self._log(line),
    });
    this.fox = new FoxManager({
      dataDir: path.join(dataDir, 'fox'),
      binPath: foxBin,
      log: (line) => self._log(line),
    });

    // ---- dynamic state
    this.connState = 'DISCONNECTED';
    this.timerSeconds = 0;
    this.upSpeed = 0;
    this.downSpeed = 0;
    this.speedHistory = [];
    this.connectedAt = 0;
    this.activePorts = null;
    this.sysProxyApplied = false;
    this.sysProxySupported = false;
    this.sysProxyHint = '';
    this.sysProxyBackup = null;
    this.foxPowerOn = false;

    // ---- collections
    this.pings = {};
    this.pingAllRunning = false;
    this.pingingSubName = null;
    this.pingProgress = { done: 0, total: 0 };
    this.sitePings = {};
    this.sitePingRunning = false;
    this.fastestRunning = false;
    this.syncingSubs = false;
    this.syncingSubName = null;
    this.syncingPublic = false;
    this.sortedGroups = [];
    this.countryCodes = { ...(this.store.geoCache || {}) };
    this.geoAttempted = new Set();

    // ---- control
    this.connGen = 0;
    this.pingGen = 0;
    this._tickTimer = null;
    this._pollBusy = false;
    this._prevStats = null;
    this._usageDirty = false;
    this._foxPinging = false;
    this._foxInitStarted = false;
    this._disposed = false;
  }

  _log(line) {
    const ts = new Date().toTimeString().slice(0, 8);
    const entry = `[${ts}] ${line}`;
    this.logs.push(entry);
    if (this.logs.length > 240) this.logs.shift();
    this.log(entry);
  }

  // ------------------------------------------------------------- lifecycle

  async init() {
    // A previous run may have died while the system proxy was pointed at us.
    const pendingBackup = this.store.data.sysProxyBackup;
    if (pendingBackup) {
      try { await sysproxy.restore(pendingBackup); } catch (_) { /* ignore */ }
      this.store.data.sysProxyBackup = null;
      this.store.save();
    }
    try {
      const cap = await sysproxy.capability();
      this.sysProxySupported = cap.supported;
      this.sysProxyHint = cap.hint || '';
    } catch (_) { this.sysProxySupported = false; }

    this._ensureSelected();
    this.log(`ARAL VPN Desktop ${this.version} started`);
    this.broadcast();

    // FOX core starts in the background so its tabs are ready quickly.
    this._initFox().catch(() => {});

    const profiles = this.store.allProfiles();
    const hasPublic = profiles.some((p) => p.groupName === PUBLIC_SUB_NAME);
    if (!hasPublic) this.syncPublicSub(true);
    if (this.store.settings.autoSyncSubs && this.store.subs.length) {
      const dayMs = 24 * 60 * 60 * 1000;
      const oldest = Math.min(...this.store.subs.map((s) => s.lastSync || 0));
      if (!oldest || Date.now() - oldest > dayMs) {
        setTimeout(() => { this.syncSubscriptions().catch(() => {}); }, 1500);
      }
    }
    this.resolveCountryFlags(profiles);
    if (this.store.settings.autoConnect) {
      setTimeout(() => { this.connect(); }, 800);
    }
  }

  async _initFox() {
    if (this._foxInitStarted) return;
    this._foxInitStarted = true;
    try {
      await this.fox.ensureStarted();
    } catch (_) { /* state.error is set by FoxManager */ }
    if (this._disposed) return;
    this._afterFox();
  }

  async dispose() {
    this._disposed = true;
    this.connGen++;
    this._stopTick();
    try { this._flushUsage(); } catch (_) { /* ignore */ }
    try { await this.xray.stop(); } catch (_) { /* ignore */ }
    try { await this._restoreSystemProxy(); } catch (_) { /* ignore */ }
    try {
      if (this.foxPowerOn) await this.fox.powerOff();
      this.fox.stop();
    } catch (_) { /* ignore */ }
  }

  // --------------------------------------------------------------- snapshot

  _foxProfile() {
    const st = this.fox.state;
    const loc = st.locationName ? ` • ${st.locationName}` : '';
    return {
      id: FOX_ID, name: `Fox${loc}`, protocol: 'fox', address: st.socksHost, port: st.socksPort,
      uuid: st.socksUser, password: st.socksPass, source: 'fox', groupName: 'Fox',
    };
  }

  _ensureSelected() {
    const id = this.store.data.selectedId;
    const profiles = this.store.allProfiles();
    if (id === FOX_ID) {
      this.selectedProfile = this._foxProfile();
    } else {
      this.selectedProfile = profiles.find((p) => p.id === id) || profiles[0] || null;
    }
  }

  snapshot() {
    this._ensureSelected();
    const s = this.store.settings;
    return {
      version: this.version,
      platform: process.platform,
      settings: { ...s, customSubs: this.store.subs.map((x) => ({ ...x })) },
      subs: this.store.subs.map((x) => ({ ...x })),
      profiles: this.store.allProfiles().map(publicSnapshot),
      selectedId: this.selectedProfile ? this.selectedProfile.id : null,
      selectedProfile: publicSnapshot(this.selectedProfile),
      connState: this.connState,
      timerSeconds: this.timerSeconds,
      upSpeed: this.upSpeed,
      downSpeed: this.downSpeed,
      speedHistory: this.speedHistory.slice(),
      pings: { ...this.pings },
      pingAllRunning: this.pingAllRunning,
      pingingSubName: this.pingingSubName,
      pingProgress: { ...this.pingProgress },
      sitePings: { ...this.sitePings },
      sitePingRunning: this.sitePingRunning,
      fastestRunning: this.fastestRunning,
      syncingSubs: this.syncingSubs,
      syncingSubName: this.syncingSubName,
      syncingPublic: this.syncingPublic,
      sortedGroups: this.sortedGroups.slice(),
      countryCodes: { ...this.countryCodes },
      usage: this.store.usageList(),
      fox: normalizeStateForRender({ ...this.fox.state }),
      systemProxy: {
        applied: this.sysProxyApplied,
        supported: this.sysProxySupported,
        hint: this.sysProxyHint,
        socksPort: this.activePorts ? this.activePorts.socksPort : null,
        httpPort: this.activePorts ? this.activePorts.httpPort : null,
      },
      logs: this.logs.slice(-80),
      publicSubName: PUBLIC_SUB_NAME,
    };
  }

  broadcast() {
    if (this._disposed) return;
    try { this.onState(this.snapshot()); } catch (_) { /* renderer may be closing */ }
  }

  toast(text) {
    if (!text) return;
    try { this.onToast(String(text)); } catch (_) { /* ignore */ }
  }

  _afterFox() {
    this._ensureSelected();
    this.broadcast();
  }

  // ---------------------------------------------------------------- actions

  async action(method, args = []) {
    const fn = this[method];
    if (typeof fn !== 'function' || method.startsWith('_') || ['action', 'init', 'dispose', 'constructor'].includes(method)) {
      throw new Error(`Unknown action: ${method}`);
    }
    return fn.apply(this, args);
  }

  // -------------------------------------------------------------- settings

  toggleTheme() {
    this.store.settings.darkTheme = !this.store.settings.darkTheme;
    this.store.save();
    this.broadcast();
  }

  saveConnectionSettings(socksPort, testUrl, remoteDns) {
    const s = this.store.settings;
    s.socksPort = Math.min(65535, Math.max(1024, parseInt(socksPort, 10) || 10808));
    s.testUrl = String(testUrl || '').trim() || 'https://www.gstatic.com/generate_204';
    s.remoteDns = String(remoteDns || '').trim() || '1.1.1.1';
    this.store.save();
    this.toast('ذخیره شد');
    this.broadcast();
  }

  setAutoConnect(value) {
    this.store.settings.autoConnect = !!value;
    this.store.save();
    this.broadcast();
  }

  setBypassLan(value) {
    this.store.settings.bypassLan = !!value;
    this.store.save();
    this.broadcast();
  }

  setAutoSyncSubs(value) {
    this.store.settings.autoSyncSubs = !!value;
    this.store.save();
    this.broadcast();
  }

  setApplySystemProxy(value) {
    this.store.settings.applySystemProxy = !!value;
    this.store.save();
    if (value && !this.sysProxySupported) {
      this.toast(`پروکسی سیستم در این محیط در دسترس نیست${this.sysProxyHint ? ` (${this.sysProxyHint})` : ''}. پروکسی محلی استفاده می‌شود.`);
    }
    this.broadcast();
  }

  // --------------------------------------------------------- subscriptions

  _syncSubsMeta(sub, usage) {
    const info = usage || null;
    return {
      ...sub,
      lastSync: Date.now(),
      upload: info ? info.upload : sub.upload,
      download: info ? info.download : sub.download,
      total: info ? info.total : sub.total,
      expire: info ? info.expire : sub.expire,
    };
  }

  async _fetchSubscription(name, url, source = 'sub') {
    const base = { name, url, lastSync: 0, pinned: false, upload: 0, download: 0, total: 0, expire: 0 };
    if (!url || !/^https?:\/\//i.test(String(url).trim())) {
      return { profiles: [], error: 'آدرس سابسکریپشن نامعتبر است', usage: null, subscription: base };
    }
    try {
      const res = await fetch(url.trim(), {
        headers: { 'User-Agent': 'v2rayNG/1.8.23' },
        redirect: 'follow',
        signal: AbortSignal.timeout(20000),
      });
      if (!res.ok) {
        return { profiles: [], error: `خطای سرور: HTTP ${res.status}`, usage: null, subscription: base };
      }
      const usage = parseUserInfo(res.headers.get('subscription-userinfo'));
      const body = await res.text();
      if (!body || !body.trim()) {
        return { profiles: [], error: 'پاسخ خالی از سرور', usage, subscription: base };
      }
      const profiles = parseSubscriptionBody(body, name, source);
      if (!profiles.length) {
        return { profiles: [], error: 'هیچ کانفیگ معتبری در پاسخ نبود', usage, subscription: base };
      }
      return { profiles, error: null, usage, subscription: base };
    } catch (e) {
      return { profiles: [], error: e.name === 'TimeoutError' ? 'خطای شبکه (مهلت تمام شد)' : (e.message || 'خطای شبکه'), usage: null, subscription: base };
    }
  }

  async syncPublicSub(silent = false) {
    if (this.syncingPublic) return;
    this.syncingPublic = true;
    this.broadcast();
    try {
      const result = await this._fetchSubscription(PUBLIC_SUB_NAME, PUBLIC_SUB_URL);
      if (!result.error && result.profiles.length) {
        const kept = this.store.data.subProfiles.filter((p) => p.groupName !== PUBLIC_SUB_NAME);
        this.store.data.subProfiles = kept.concat(result.profiles);
        this.store.save();
        this._afterProfilesChanged();
        if (!silent) this.toast(`${result.profiles.length} کانفیگ از «${PUBLIC_SUB_NAME}» دریافت شد`);
      } else if (!silent) {
        this.toast(result.error || 'دریافت ساب عمومی ناموفق بود');
      }
    } catch (e) {
      if (!silent) this.toast(e.message || 'دریافت ساب عمومی ناموفق بود');
    } finally {
      this.syncingPublic = false;
      this.broadcast();
    }
  }

  async syncSubscriptions() {
    if (this.syncingSubs || this.syncingSubName) return;
    this.syncingSubs = true;
    this.broadcast();
    try {
      const subs = this.store.subs.slice();
      const previous = this.store.data.subProfiles.slice();
      const existing = previous.filter((p) => p.groupName);
      const updated = [];
      let errors = 0;
      let fetched = 0;
      for (const sub of subs) {
        const result = await this._fetchSubscription(sub.name, sub.url);
        if (!result.error && result.profiles.length) {
          for (let i = existing.length - 1; i >= 0; i--) {
            if (existing[i].groupName === sub.name) existing.splice(i, 1);
          }
          existing.push(...result.profiles);
          fetched += result.profiles.length;
          updated.push(this._syncSubsMeta(sub, result.usage));
        } else {
          errors++;
          updated.push(sub);
        }
      }
      if (errors > 0) existing.push(...previous.filter((p) => !p.groupName));
      const names = new Set(subs.map((s) => s.name));
      this.store.data.subProfiles = existing.filter((p) => names.has(p.groupName) || p.groupName === PUBLIC_SUB_NAME);
      this.store.data.subs = updated;
      this.store.save();
      this._afterProfilesChanged();
      this.toast(`${fetched} کانفیگ دریافت شد، ${errors} اشتراک خطا داشت`);
    } catch (e) {
      this.toast(e.message || 'به‌روزرسانی اشتراک‌ها ناموفق بود');
    } finally {
      this.syncingSubs = false;
      this.broadcast();
    }
  }

  async syncSubscription(name) {
    if (this.syncingSubName || this.syncingSubs) return;
    const sub = this.store.subs.find((s) => s.name === name);
    if (!sub) return;
    this.syncingSubName = name;
    this.broadcast();
    try {
      const result = await this._fetchSubscription(sub.name, sub.url);
      if (!result.error && result.profiles.length) {
        const kept = this.store.data.subProfiles.filter((p) => p.groupName !== name);
        this.store.data.subProfiles = kept.concat(result.profiles);
        this.store.data.subs = this.store.subs.map((s) => (s.name === name ? this._syncSubsMeta(s, result.usage) : s));
        this.store.save();
        this._afterProfilesChanged();
        this.toast(`${result.profiles.length} کانفیگ از «${name}» دریافت شد`);
      } else {
        this.toast(result.error || `به‌روزرسانی «${name}» ناموفق بود`);
      }
    } catch (e) {
      this.toast(e.message || `به‌روزرسانی «${name}» ناموفق بود`);
    } finally {
      this.syncingSubName = null;
      this.broadcast();
    }
  }

  addSubscription(name, url) {
    const trimmedName = String(name || '').trim();
    const trimmedUrl = String(url || '').trim();
    if (!trimmedName || !/^https?:\/\//i.test(trimmedUrl)) {
      this.toast('نام یا آدرس سابسکریپشن نامعتبر است');
      return;
    }
    const subs = this.store.subs.filter((s) => s.name !== trimmedName);
    subs.push({ name: trimmedName, url: trimmedUrl, lastSync: 0, pinned: false, upload: 0, download: 0, total: 0, expire: 0 });
    this.store.data.subs = subs;
    this.store.save();
    this.toast('ذخیره شد');
    this.broadcast();
  }

  deleteSubscription(name) {
    this.store.data.subs = this.store.subs.filter((s) => s.name !== name);
    this.store.data.subProfiles = this.store.data.subProfiles.filter((p) => p.groupName !== name);
    if (this.selectedProfile && this.selectedProfile.groupName === name) {
      this.store.data.selectedId = null;
    }
    this.store.save();
    this._afterProfilesChanged();
  }

  updateSubscription(oldName, newName, newUrl) {
    const trimmedName = String(newName || '').trim();
    const trimmedUrl = String(newUrl || '').trim();
    if (!trimmedName || !/^https?:\/\//i.test(trimmedUrl)) {
      this.toast('نام یا آدرس سابسکریپشن نامعتبر است');
      return;
    }
    if (trimmedName !== oldName && this.store.subs.some((s) => s.name === trimmedName)) {
      this.toast('سابی با این نام وجود دارد');
      return;
    }
    this.store.data.subs = this.store.subs.map((s) => (s.name === oldName ? { ...s, name: trimmedName, url: trimmedUrl } : s));
    if (trimmedName !== oldName) {
      this.store.data.subProfiles = this.store.data.subProfiles.map((p) => (p.groupName === oldName ? { ...p, groupName: trimmedName } : p));
      this.sortedGroups = this.sortedGroups.map((g) => (g === oldName ? trimmedName : g));
    }
    this.store.save();
    this._afterProfilesChanged();
    this.toast('ذخیره شد');
  }

  togglePinSubscription(name) {
    this.store.data.subs = this.store.subs.map((s) => (s.name === name ? { ...s, pinned: !s.pinned } : s));
    this.store.save();
    this.broadcast();
  }

  _afterProfilesChanged() {
    this._ensureSelected();
    this.resolveCountryFlags(this.store.allProfiles());
    this.broadcast();
  }

  // ---------------------------------------------------------- manual configs

  addManualProfile(profile) {
    if (!profile) return;
    const existing = this.store.data.manualProfiles.slice();
    existing.push({ ...profile, source: 'manual' });
    this.store.data.manualProfiles = existing;
    this.store.save();
    this._afterProfilesChanged();
    this.toast('ذخیره شد');
  }

  addManualLinks(text) {
    const existing = this.store.data.manualProfiles.slice();
    let added = 0;
    let failed = 0;
    for (const raw of String(text || '').split(/\r?\n/)) {
      const line = raw.trim();
      if (!line) continue;
      const parsed = require('./parser').parseShareLink(line, 'manual');
      if (!parsed) {
        if (!line.startsWith('#')) failed++;
      } else {
        const idx = existing.findIndex((p) => p.rawLink === line);
        if (idx >= 0) existing.splice(idx, 1);
        existing.push(parsed);
        added++;
      }
    }
    this.store.data.manualProfiles = existing;
    this.store.save();
    this._afterProfilesChanged();
    this.toast(`${added} کانفیگ اضافه شد، ${failed} خطا`);
  }

  deleteProfile(id) {
    const profile = this.store.allProfiles().find((p) => p.id === id);
    if (!profile) return;
    if (profile.source === 'manual') {
      this.store.data.manualProfiles = this.store.data.manualProfiles.filter((p) => p.id !== id);
    } else {
      this.store.data.subProfiles = this.store.data.subProfiles.filter((p) => p.id !== id);
    }
    if (this.store.data.selectedId === id) this.store.data.selectedId = null;
    this.store.save();
    this._afterProfilesChanged();
    this.toast('حذف شد');
  }

  profileShareLink(id) {
    const profile = this.store.allProfiles().find((p) => p.id === id);
    return profile ? toShareLink(profile) : null;
  }

  selectProfile(id) {
    const profiles = this.store.allProfiles();
    if (id !== FOX_ID && !profiles.some((p) => p.id === id)) return;
    this.store.data.selectedId = id;
    this.store.save();
    this._ensureSelected();
    this.broadcast();
  }

  toggleGroupSort(groupKey) {
    if (this.sortedGroups.includes(groupKey)) {
      this.sortedGroups = this.sortedGroups.filter((g) => g !== groupKey);
    } else {
      this.sortedGroups = this.sortedGroups.concat(groupKey);
    }
    this.broadcast();
  }

  subConfigsText(name) {
    return this.store.allProfiles()
      .filter((p) => p.source === 'sub' && p.groupName === name)
      .map((p) => toShareLink(p))
      .filter(Boolean)
      .join('\n');
  }

  async downloadSubFile(name) {
    const text = this.subConfigsText(name);
    if (!this.saveFile) return false;
    const safe = String(name || 'subscription').trim().replace(/[\\/:*?"<>|]/g, '_') || 'subscription';
    const ok = await this.saveFile(`${safe}.txt`, text);
    if (ok) this.toast('فایل ذخیره شد');
    return ok;
  }

  async copyText(text) {
    // Implemented by the host (Electron clipboard or navigator.clipboard).
    return String(text || '');
  }

  async openUrl(url) {
    try { await this.openExternal(String(url)); } catch (_) { /* ignore */ }
  }

  // ----------------------------------------------------------------- geoip

  async _lookupCountry(address) {
    const host = String(address || '').trim();
    if (!host) return null;
    let ip = host;
    if (!/^\d{1,3}(\.\d{1,3}){3}$/.test(host)) {
      try {
        const res = await dns.promises.lookup(host, { family: 0 });
        ip = res.address;
      } catch (_) { return null; }
    }
    try {
      const res = await fetch(`https://ipwho.is/${encodeURIComponent(ip)}?fields=success,country,country_code`, {
        headers: { 'User-Agent': 'ARAL-VPN' }, signal: AbortSignal.timeout(8000),
      });
      if (res.ok) {
        const json = await res.json();
        if (json && json.success && /^[A-Za-z]{2}$/.test(json.country_code || '')) return json.country_code.toUpperCase();
      }
    } catch (_) { /* try fallback */ }
    try {
      const res = await fetch(`https://api.country.is/${encodeURIComponent(ip)}`, {
        headers: { 'User-Agent': 'ARAL-VPN' }, signal: AbortSignal.timeout(8000),
      });
      if (res.ok) {
        const json = await res.json();
        if (json && /^[A-Za-z]{2}$/.test(json.country || '')) return json.country.toUpperCase();
      }
    } catch (_) { /* unknown */ }
    return null;
  }

  async resolveCountryFlags(profiles) {
    const cached = this.countryCodes;
    const missing = [...new Set((profiles || []).map((p) => p.address).filter((a) => a && !(a in cached) && !this.geoAttempted.has(a)))];
    if (!missing.length) return;
    missing.forEach((a) => this.geoAttempted.add(a));
    (async () => {
      for (let i = 0; i < missing.length; i += 4) {
        const batch = missing.slice(i, i + 4);
        const found = await Promise.all(batch.map(async (address) => [address, await this._lookupCountry(address)]));
        let changed = false;
        for (const [address, code] of found) {
          if (code) {
            this.countryCodes[address] = code;
            this.store.data.geoCache[address] = code;
            changed = true;
          }
        }
        if (changed) {
          this.store.save();
          this.broadcast();
        }
      }
    })().catch(() => {});
  }

  // ------------------------------------------------------------------- ping

  _activePingToken() { return this.pingGen; }

  async _testInWaves(targets) {
    const token = this._activePingToken();
    const results = [];
    if (!targets.length) return results;
    let tested = 0;
    this.pingProgress = { done: 0, total: targets.length };
    for (let i = 0; i < targets.length; i += PING_CONCURRENCY) {
      if (token !== this._activePingToken()) break;
      const batch = targets.slice(i, i + PING_CONCURRENCY);
      for (const p of batch) this.pings[p.id] = PING_TESTING;
      this.broadcast();
      const wave = await Promise.all(batch.map(async (p) => {
        let ms;
        if (p.protocol === 'fox') {
          const st = this.fox.state;
          try { ms = await httpViaSocks({ host: st.socksHost, port: st.socksPort, user: st.socksUser, pass: st.socksPass }, this.store.settings.testUrl, 9000); }
          catch (_) { ms = PING_FAIL; }
        } else {
          ms = await this.xray.measureDelay(p, this.store.settings, this.store.settings.testUrl);
        }
        return [p, Math.trunc(Number(ms) || PING_FAIL)];
      }));
      if (token !== this._activePingToken()) break;
      for (const [p, ms] of wave) {
        this.pings[p.id] = ms;
        results.push([p, ms]);
      }
      tested += batch.length;
      this.pingProgress = { done: tested, total: targets.length };
      this.broadcast();
      await sleep(90);
    }
    if (token !== this._activePingToken()) {
      for (const key of Object.keys(this.pings)) {
        if (this.pings[key] === PING_TESTING) delete this.pings[key];
      }
    }
    return results;
  }

  async pingProfile(id) {
    const profile = this.store.allProfiles().find((p) => p.id === id);
    if (!profile) return;
    this.pings[id] = PING_TESTING;
    this.broadcast();
    let ms;
    if (profile.protocol === 'fox') {
      const st = this.fox.state;
      try { ms = await httpViaSocks({ host: st.socksHost, port: st.socksPort, user: st.socksUser, pass: st.socksPass }, this.store.settings.testUrl, 9000); }
      catch (_) { ms = PING_FAIL; }
    } else {
      ms = await this.xray.measureDelay(profile, this.store.settings, this.store.settings.testUrl);
    }
    this.pings[id] = Math.trunc(Number(ms) || PING_FAIL);
    this.broadcast();
  }

  async pingAll() {
    if (this.pingAllRunning || this.pingingSubName) return;
    const token = ++this.pingGen;
    this.pingAllRunning = true;
    this.broadcast();
    try {
      const targets = this.store.allProfiles();
      await this._testInWaves(targets);
      if (token === this.pingGen) {
        const groups = new Set(this.sortedGroups);
        for (const p of targets) {
          const key = p.source === 'manual' ? 'manual' : p.groupName;
          if (key) groups.add(key);
        }
        this.sortedGroups = [...groups];
      }
    } finally {
      if (token === this.pingGen) {
        this.pingAllRunning = false;
        this.pingProgress = { done: 0, total: 0 };
      }
      this.broadcast();
    }
  }

  async pingSubscription(name) {
    if (this.pingingSubName || this.pingAllRunning) return;
    const targets = this.store.allProfiles().filter((p) => p.source === 'sub' && p.groupName === name);
    if (!targets.length) return;
    const token = ++this.pingGen;
    this.pingingSubName = name;
    this.broadcast();
    try {
      await this._testInWaves(targets);
      if (token === this.pingGen && !this.sortedGroups.includes(name)) this.sortedGroups = this.sortedGroups.concat(name);
    } finally {
      if (token === this.pingGen) {
        this.pingingSubName = null;
        this.pingProgress = { done: 0, total: 0 };
      }
      this.broadcast();
    }
  }

  cancelPing() {
    this.pingGen++;
    this.pingAllRunning = false;
    this.pingingSubName = null;
    this.pingingSubName = null;
    this.fastestRunning = false;
    this.sitePingRunning = false;
    for (const key of Object.keys(this.pings)) if (this.pings[key] === PING_TESTING) delete this.pings[key];
    for (const key of Object.keys(this.sitePings)) if (this.sitePings[key] === PING_TESTING) delete this.sitePings[key];
    this.pingProgress = { done: 0, total: 0 };
    this.toast('تست پینگ لغو شد');
    this.broadcast();
  }

  async autoSelectFastest() {
    if (this.fastestRunning || this.pingAllRunning) return;
    const targets = this.store.allProfiles();
    if (!targets.length) { this.toast('هیچ کانفیگی موجود نیست. ابتدا کانفیگی انتخاب یا اضافه کنید.'); return; }
    const token = ++this.pingGen;
    this.fastestRunning = true;
    this.broadcast();
    try {
      const results = await this._testInWaves(targets);
      if (token !== this.pingGen) return;
      let best = null;
      let bestMs = Infinity;
      for (const [p, ms] of results) {
        if (ms >= 0 && ms < bestMs) { best = p; bestMs = ms; }
      }
      if (best) {
        this.selectProfile(best.id);
        this.toast(`سریع‌ترین سرور: ${best.name} (${bestMs} میلی‌ثانیه)`);
      } else {
        this.toast('هیچ سروری پاسخ نداد');
      }
    } finally {
      if (token === this.pingGen) {
        this.fastestRunning = false;
        this.pingProgress = { done: 0, total: 0 };
        this.broadcast();
      }
    }
  }

  async pingSites() {
    if (this.sitePingRunning) return;
    const profile = this.selectedProfile || this.store.allProfiles()[0];
    if (!profile) { this.toast('هیچ کانفیگی موجود نیست. ابتدا کانفیگی انتخاب یا اضافه کنید.'); return; }
    const token = ++this.pingGen;
    this.sitePingRunning = true;
    this.broadcast();
    try {
      const results = {};
      for (const [name, url] of PING_SITES) {
        if (token !== this.pingGen) return;
        this.sitePings = { ...results, [name]: PING_TESTING };
        this.broadcast();
        let ms;
        if (profile.protocol === 'fox') {
          const st = this.fox.state;
          try { ms = await httpViaSocks({ host: st.socksHost, port: st.socksPort, user: st.socksUser, pass: st.socksPass }, url, 9000); }
          catch (_) { ms = PING_FAIL; }
        } else {
          ms = await this.xray.measureDelay(profile, this.store.settings, url);
        }
        results[name] = Math.trunc(Number(ms) || PING_FAIL);
        if (token !== this.pingGen) return;
        this.sitePings = { ...results };
        this.broadcast();
      }
    } finally {
      if (token === this.pingGen) {
        this.sitePingRunning = false;
        this.broadcast();
      }
    }
  }

  getLogs() {
    return this.logs.slice(-80);
  }

  // --------------------------------------------------------------- connect

  connect() {
    if (this.connState !== 'DISCONNECTED') return;
    const profile = this.selectedProfile;
    if (!profile) {
      this.toast('هیچ کانفیگی موجود نیست. ابتدا کانفیگی انتخاب یا اضافه کنید.');
      return;
    }
    this.connState = 'CONNECTING';
    this.timerSeconds = 0;
    this.upSpeed = 0;
    this.downSpeed = 0;
    this.speedHistory = [];
    this.activePorts = null;
    this.broadcast();
    this._connectFlow({ ...profile }).catch(() => {});
  }

  async _connectFlow(profile) {
    const gen = ++this.connGen;
    try {
      if (profile.protocol === 'fox') {
        try {
          const ep = await this.fox.prepareForConnect();
          if (gen !== this.connGen) { await this.fox.powerOff(); return; }
          this.foxPowerOn = true;
          profile.address = ep.host;
          profile.port = ep.port;
          profile.uuid = ep.user;
          profile.password = ep.pass;
        } catch (e) {
          if (e.message === 'NO_ACCOUNT') throw new Error('ابتدا در اپ FOX با حساب فایرفاکس وارد شوید.');
          throw e;
        }
      }
      if (!isProtocolSupported(profile)) {
        throw new Error(`پروتکل ${String(profile.protocol || '').toUpperCase()} توسط هسته Xray پشتیبانی نمی‌شود`);
      }
      const ports = await this.xray.start(profile, this.store.settings, { socksPort: this.store.settings.socksPort });
      if (gen !== this.connGen) { await this.xray.stop(); return; }
      this.activePorts = ports;
      this.xray.onExit = (code, signal) => {
        if (this.connState === 'CONNECTED' || this.connState === 'CONNECTING') {
          this.toast('هسته Xray به‌طور غیرمنتظره متوقف شد');
          this._disconnectFlow().catch(() => {});
        }
      };

      if (this.store.settings.applySystemProxy) {
        try {
          const backups = await sysproxy.apply('127.0.0.1', ports.socksPort);
          this.sysProxyBackup = backups;
          this.store.data.sysProxyBackup = backups;
          this.store.save();
          this.sysProxyApplied = true;
        } catch (e) {
          if (e && Array.isArray(e.backups)) {
            this.sysProxyBackup = e.backups;
            this.store.data.sysProxyBackup = e.backups;
            this.store.save();
          }
          this.sysProxyApplied = false;
          this.toast(`پروکسی سیستم اعمال نشد؛ پروکسی محلی روی 127.0.0.1:${ports.socksPort} فعال است.`);
        }
        if (gen !== this.connGen) {
          await this.xray.stop();
          await this._restoreSystemProxy();
          return;
        }
      }

      this.connectedAt = Date.now();
      this.connState = 'CONNECTED';
      this._prevStats = null;
      this._usageDirty = false;
      this._startTick();
      this._log(`connected: ${profile.name} (SOCKS 127.0.0.1:${ports.socksPort}, HTTP 127.0.0.1:${ports.httpPort})`);
      this.broadcast();
    } catch (e) {
      if (gen !== this.connGen) return;
      await this.xray.stop().catch(() => {});
      await this._restoreSystemProxy().catch(() => {});
      if (this.foxPowerOn) { try { await this.fox.powerOff(); } catch (_) { /* ignore */ } this.foxPowerOn = false; }
      this.connState = 'DISCONNECTED';
      this.timerSeconds = 0;
      this.upSpeed = 0;
      this.downSpeed = 0;
      this.speedHistory = [];
      this.activePorts = null;
      this.toast(branded(e.message || 'اتصال ناموفق بود'));
      this._afterFox();
    }
  }

  disconnect() {
    if (this.connState === 'DISCONNECTED' || this.connState === 'STOPPING') return;
    this.connState = 'STOPPING';
    this.broadcast();
    this._disconnectFlow().catch(() => {});
  }

  async _disconnectFlow() {
    this.connGen++;
    this._stopTick();
    this._flushUsage();
    await this.xray.stop().catch(() => {});
    await this._restoreSystemProxy().catch(() => {});
    if (this.foxPowerOn) {
      try { await this.fox.powerOff(); } catch (_) { /* ignore */ }
      this.foxPowerOn = false;
    }
    this.connState = 'DISCONNECTED';
    this.timerSeconds = 0;
    this.upSpeed = 0;
    this.downSpeed = 0;
    this.speedHistory = [];
    this.activePorts = null;
    this._prevStats = null;
    this.broadcast();
  }

  async _restoreSystemProxy() {
    const backups = this.sysProxyBackup || this.store.data.sysProxyBackup;
    this.sysProxyApplied = false;
    if (backups) {
      await sysproxy.restore(backups).catch(() => {});
    }
    this.sysProxyBackup = null;
    this.store.data.sysProxyBackup = null;
    this.store.save();
  }

  _startTick() {
    this._stopTick();
    this._tickTimer = setInterval(() => { this._pollTraffic(); }, 1000);
    if (this._tickTimer.unref) this._tickTimer.unref();
  }

  _stopTick() {
    if (this._tickTimer) clearInterval(this._tickTimer);
    this._tickTimer = null;
    this._pollBusy = false;
  }

  _flushUsage() {
    if (this._usageDirty) {
      this._usageDirty = false;
      this.store.save();
    }
  }

  async _pollTraffic() {
    if (this._pollBusy || this.connState !== 'CONNECTED') return;
    this._pollBusy = true;
    const gen = this.connGen;
    try {
      const stat = await this.xray.queryTraffic();
      if (gen !== this.connGen || this.connState !== 'CONNECTED') return;
      if (stat) {
        if (!this._prevStats) {
          this._prevStats = stat;
        } else {
          const up = Math.max(0, stat.up - this._prevStats.up);
          const down = Math.max(0, stat.down - this._prevStats.down);
          this._prevStats = stat;
          this.upSpeed = up;
          this.downSpeed = down;
          this.speedHistory = this.speedHistory.concat([{ up, down }]).slice(-48);
          if (up > 0 || down > 0) {
            this.store.addUsage(up, down);
            this._usageDirty = true;
          }
        }
      }
      this.timerSeconds = Math.floor((Date.now() - this.connectedAt) / 1000);
      this._flushUsage();
      this.onTick({
        timerSeconds: this.timerSeconds, upSpeed: this.upSpeed, downSpeed: this.downSpeed,
        speedHistory: this.speedHistory.slice(), usage: this.store.usageList(),
      });
    } finally {
      this._pollBusy = false;
    }
  }

  // ----------------------------------------------------------------- FOX UI

  async foxRetryStart() {
    this._foxInitStarted = false;
    this.fox.stop();
    await this._initFox();
  }

  async foxRefresh() {
    await this.fox.refresh();
    this._afterFox();
  }

  async foxAutoPing() {
    if (this._foxPinging) return false;
    const st = this.fox.state;
    if (!st.running) return false;
    if (!this.fox.needsPing(st.locations)) return false;
    return this.foxTestLocations(false);
  }

  async foxTestLocations(showErrors = true) {
    if (this._foxPinging) return false;
    this._foxPinging = true;
    this.fox.state = { ...this.fox.state, pinging: true };
    this._afterFox();
    try {
      await this.fox.testLocations();
      return true;
    } catch (e) {
      if (showErrors) this.toast(branded(e.message || 'اتصال Fox ناموفق بود'));
      return false;
    } finally {
      this._foxPinging = false;
      this._afterFox();
    }
  }

  async foxSetLocation(code) {
    try {
      await this.fox.setLocation(code);
    } catch (e) {
      this.toast(branded(e.message || 'اتصال Fox ناموفق بود'));
    }
    this._afterFox();
  }

  async foxActivate(id) {
    try { await this.fox.activateAccount(id); } catch (e) { this.toast(branded(e.message || 'اتصال Fox ناموفق بود')); }
    this._afterFox();
  }

  async foxSetEnabled(id, enabled) {
    try { await this.fox.setAccountEnabled(id, enabled); } catch (e) { this.toast(branded(e.message || 'اتصال Fox ناموفق بود')); }
    this._afterFox();
  }

  async foxRemoveAccount(id) {
    try { await this.fox.removeAccount(id); } catch (e) { this.toast(branded(e.message || 'اتصال Fox ناموفق بود')); }
    this._afterFox();
  }

  async foxRefreshAccount(id) {
    try { await this.fox.refreshAccount(id); } catch (e) { this.toast(branded(e.message || 'اتصال Fox ناموفق بود')); }
    this._afterFox();
  }

  async foxRefreshQuotasIfStale() {
    if (!this.fox.state.running || !this.fox.state.accounts.length) return;
    try { await this.fox.refreshStaleQuotas(); } catch (_) { /* ignore */ }
    this._afterFox();
  }

  async foxSignIn(email, password) {
    return this.fox.startSignIn(String(email || '').trim(), String(password || ''));
  }

  async foxAnswer(id, value) {
    return this.fox.answerSignIn(id, String(value));
  }

  async foxSignInState(id) {
    return this.fox.signInState(id);
  }

  async foxCancelSignIn(id) {
    await this.fox.cancelSignIn(id);
  }

  async foxStartSignInAgain(accountId) {
    return this.fox.startSignInAgain(accountId);
  }

  async foxSignInDone() {
    try {
      await this.fox.refresh();
      await this.fox.refreshStaleQuotas();
    } catch (_) { /* ignore */ }
    this._afterFox();
  }

  async foxBrowserProxyOpen() {
    return this.fox.openSignInProxy();
  }

  async foxBrowserProxyClose() {
    await this.fox.closeSignInProxy();
  }

  async foxBrowserSignIn(email, token) {
    const started = await this.fox.startBrowserSignIn(String(email || '').trim(), String(token || '').trim().toLowerCase());
    if (started.step === 'done') {
      await this.foxSignInDone();
      return { done: true, started };
    }
    if (started.finished) return { done: false, started };
    const id = started.id;
    const deadline = Date.now() + 120_000;
    while (Date.now() < deadline) {
      await sleep(1000);
      let next;
      try { next = await this.fox.signInState(id); } catch (_) { continue; }
      if (next.step === 'done') {
        await this.foxSignInDone();
        return { done: true, started: next };
      }
      if (next.finished) return { done: false, started: next };
    }
    await this.fox.cancelSignIn(id);
    return { done: false, started };
  }

  async foxCoreConfig() {
    try { return await this.fox.coreConfig(); } catch (e) { this.toast(branded(e.message || 'اتصال Fox ناموفق بود')); return null; }
  }

  async foxSaveConfig(updates) {
    try {
      const cfg = await this.fox.coreConfig();
      for (const u of updates || []) require('./util').setJsonPath(cfg, u.path, u.value);
      await this.fox.saveCoreConfig(cfg);
      this._afterFox();
      return { ok: true, config: cfg };
    } catch (e) {
      this.toast(branded(e.message || 'اتصال Fox ناموفق بود'));
      this._afterFox();
      return { ok: false, config: null };
    }
  }

  async foxResetConfig() {
    try {
      await this.fox.resetCoreSettings();
      this._afterFox();
      return true;
    } catch (e) {
      this.toast(branded(e.message || 'اتصال Fox ناموفق بود'));
      this._afterFox();
      return false;
    }
  }

  async foxLogs() {
    try { return await this.fox.logs(); } catch (_) { return []; }
  }
}

module.exports = { DesktopService, PING_SITES, PUBLIC_SUB_NAME, PUBLIC_SUB_URL, flagEmoji, b64Decode };
