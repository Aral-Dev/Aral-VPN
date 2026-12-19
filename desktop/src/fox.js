'use strict';

/**
 * FOX: wrapper around the bundled open-source Firefox VPN core
 * (armanlife/arman-vpn-client, GPL-3.0), run as a child process on desktop.
 *
 * The core signs in to Firefox Accounts, obtains a Guardian ProxyPass and
 * serves a loopback SOCKS5 proxy. Xray uses that proxy as its outbound, so FOX
 * locations behave like any other ARAL config. The local API is the same one
 * the Android build talks to (127.0.0.1:10820, X-Local-Token).
 */

const fs = require('fs');
const path = require('path');
const http = require('http');
const net = require('net');
const { spawn } = require('child_process');
const { sleep } = require('./util');

const HOST = '127.0.0.1';
const DASH_PORT = 10820;
const BASE = `http://${HOST}:${DASH_PORT}`;
const FOX_ID = 'fox';

function branded(text) {
  return String(text || '')
    .replace(/Arman VPN app/g, 'ARAL VPN')
    .replace(/Arman VPN/g, 'ARAL VPN')
    .replace(/arman-vpn/g, 'ARAL')
    .replace(/Arman/g, 'ARAL');
}

function emptyState() {
  return {
    starting: false, running: false, error: null, phase: '', message: '', code: '',
    accounts: [], locations: [], selectedCountry: '', locationName: '',
    socksHost: HOST, socksPort: 10810, socksUser: '', socksPass: '',
    pinging: false, lastPingAt: 0,
  };
}

function withUsageMeta(u) {
  if (!u) return null;
  const unlimited = !!u.unlimited;
  const limitBytes = Number(u.limitBytes) || 0;
  const remainingBytes = Number(u.remainingBytes) || 0;
  const usedBytes = unlimited || limitBytes <= 0 ? 0 : Math.max(0, limitBytes - remainingBytes);
  const usedPercent = unlimited || limitBytes <= 0 ? 0 : Math.min(100, Math.max(0, (usedBytes * 100) / limitBytes));
  return { ...u, usedBytes, usedPercent };
}

function normalizeStateForRender(st) {
  return {
    ...st,
    accounts: (st.accounts || []).map((a) => ({ ...a, usage: withUsageMeta(a.usage) })),
  };
}

class FoxManager {
  constructor({ dataDir, binPath, log = () => {} }) {
    this.dataDir = dataDir;
    this.binPath = binPath ? path.resolve(binPath) : binPath;
    this.log = log;
    this.state = emptyState();
    this.proc = null;
    this.token = null;
    this.refreshStaleBusy = false;
  }

  _prepareConfig() {
    fs.mkdirSync(this.dataDir, { recursive: true });
    const file = path.join(this.dataDir, 'config.json');
    let root = {};
    let existed = false;
    try {
      if (fs.existsSync(file)) {
        root = JSON.parse(fs.readFileSync(file, 'utf8')) || {};
        existed = true;
      }
    } catch (_) { root = {}; existed = false; }
    let changed = !existed;
    if (!root.proxy || typeof root.proxy !== 'object') { root.proxy = {}; changed = true; }
    const proxy = root.proxy;
    if (proxy.listen !== `${HOST}:10810`) { proxy.listen = `${HOST}:10810`; changed = true; }
    if (!proxy.username || !proxy.password) {
      proxy.username = `proxy${1000 + Math.floor(Math.random() * 9000)}`;
      const alphabet = 'ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnpqrstuvwxyz23456789';
      let pw = '';
      for (let i = 0; i < 16; i++) pw += alphabet[Math.floor(Math.random() * alphabet.length)];
      proxy.password = pw;
      changed = true;
    }
    if (!root.dashboard || typeof root.dashboard !== 'object') { root.dashboard = {}; changed = true; }
    const dash = root.dashboard;
    if (dash.enabled === false) { dash.enabled = true; changed = true; }
    if (dash.listen !== `${HOST}:${DASH_PORT}`) { dash.listen = `${HOST}:${DASH_PORT}`; changed = true; }
    if (changed) fs.writeFileSync(file, JSON.stringify(root, null, 2), { mode: 0o600 });
  }

  /** Blocking-friendly start: call from async code, awaits readiness. */
  async ensureStarted() {
    if (this.proc && this.proc.exitCode == null && this.token) return true;
    if (this.proc && this.proc.exitCode == null) {
      // Still starting from a parallel call: wait for it.
      const deadline = Date.now() + 16_000;
      while (Date.now() < deadline) {
        if (this.token && await this._statusOk()) return true;
        if (this.proc == null || this.proc.exitCode != null) break;
        await sleep(150);
      }
    }
    this.state = { ...this.state, starting: true, error: null };
    try {
      if (!fs.existsSync(this.binPath)) {
        throw new Error('Fox core binary is missing for this platform');
      }
      this._prepareConfig();
      this.token = null;
      const logPath = path.join(this.dataDir, 'fox.log');
      const out = fs.openSync(logPath, 'a');
      const child = spawn(this.binPath, ['-data-dir', this.dataDir, '-app'], {
        cwd: this.dataDir,
        stdio: ['pipe', out, out],
        env: { ...process.env },
      });
      this.proc = child;
      child.once('exit', () => {
        if (this.proc === child) {
          this.proc = null;
          this.token = null;
          this.state = { ...this.state, running: false, starting: false };
        }
      });
      child.stdin.on('error', () => { /* core exited */ });

      const deadline = Date.now() + 16_000;
      while (Date.now() < deadline) {
        const tokenFile = path.join(this.dataDir, 'local-api.token');
        try {
          const tk = fs.readFileSync(tokenFile, 'utf8').trim();
          if (tk) {
            this.token = tk;
            const ok = await this._statusOk();
            if (ok) {
              await this.refresh();
              this.state = { ...this.state, starting: false, running: true, error: null };
              return true;
            }
          }
        } catch (_) { /* token not written yet */ }
        if (child.exitCode != null) break;
        await sleep(200);
      }
      let tail = '';
      try { tail = fs.readFileSync(path.join(this.dataDir, 'fox.log'), 'utf8').trim().split('\n').slice(-4).join(' | '); } catch (_) { /* ignore */ }
      try { if (child.exitCode == null) child.kill('SIGKILL'); } catch (_) { /* ignore */ }
      this.proc = null;
      this.token = null;
      const exited = child.exitCode != null;
      this.log(`[fox] core did not start (exited=${exited}): ${tail}`);
      this.state = {
        ...this.state, starting: false, running: false,
        error: exited ? 'Fox core stopped while starting' : 'Fox core did not start in time',
      };
      return false;
    } catch (e) {
      this.proc = null;
      this.token = null;
      this.state = { ...this.state, starting: false, running: false, error: e.message || String(e) };
      return false;
    }
  }

  stop() {
    const p = this.proc;
    this.proc = null;
    this.token = null;
    if (p && p.exitCode == null) {
      try { p.kill('SIGTERM'); } catch (_) { /* ignore */ }
      setTimeout(() => { try { if (p.exitCode == null) p.kill('SIGKILL'); } catch (_) { /* ignore */ } }, 1200).unref();
    }
    this.state = { ...this.state, running: false, starting: false, phase: '', message: '', code: '' };
  }

  _statusOk() {
    return this.request('GET', '/api/status', null, 1500).then(() => true).catch(() => false);
  }

  async _alive() {
    if (!this.proc || this.proc.exitCode != null || !this.token) await this.ensureStarted();
    return !!(this.proc && this.proc.exitCode == null && this.token);
  }

  request(method, apiPath, body = null, timeoutMs = 60_000) {
    return new Promise((resolve, reject) => {
      if (!this.token) return reject(new Error('Fox core is not running'));
      const payload = body == null ? (method === 'GET' || method === 'DELETE' ? null : '{}') : JSON.stringify(body);
      const req = http.request({
        host: HOST, port: DASH_PORT, path: apiPath, method,
        headers: {
          'X-Local-Token': this.token,
          ...(payload != null ? { 'Content-Type': 'application/json', 'Content-Length': Buffer.byteLength(payload) } : {}),
        },
        timeout: timeoutMs,
      }, (res) => {
        let text = '';
        res.setEncoding('utf8');
        res.on('data', (d) => { text += d; });
        res.on('end', () => {
          let obj = {};
          try { obj = text ? JSON.parse(text) : {}; } catch (_) { obj = {}; }
          if (res.statusCode < 200 || res.statusCode >= 300) {
            reject(new Error(obj.error || `HTTP ${res.statusCode}`));
          } else {
            resolve(obj);
          }
        });
      });
      req.on('timeout', () => req.destroy(new Error('timeout')));
      req.on('error', (e) => reject(e));
      if (payload != null) req.write(payload);
      req.end();
    });
  }

  /** Reloads status, accounts, locations and proxy details into [state]. */
  async refresh() {
    if (!this.token) return;
    try {
      const status = await this.request('GET', '/api/status', null, 5000);
      const st = status.state || {};
      const accObj = await this.request('GET', '/api/accounts', null, 10_000);
      const accounts = (accObj.accounts || []).map((a) => ({
        id: String(a.id || ''),
        email: String(a.email || a.name || ''),
        status: String(a.status || ''),
        active: !!a.active,
        usedPercent: Number.isFinite(Number(a.used_percent)) ? Number(a.used_percent) : 0,
        hasPassword: !!a.has_password,
        enabled: a.enabled !== false,
        reason: String(a.reason || ''),
        usage: a.usage ? {
          unlimited: !!a.usage.unlimited,
          limitBytes: Number(a.usage.limit_bytes) || 0,
          remainingBytes: Number(a.usage.remaining_bytes) || 0,
          resetAt: String(a.usage.reset_at || ''),
          checkedAt: String(a.usage.checked_at || ''),
        } : null,
      }));
      const locObj = await this.request('GET', '/api/locations', null, 15_000);
      const locations = (locObj.locations || []).map((l) => ({
        code: String(l.code || ''),
        name: String(l.name || ''),
        city: String(l.city || ''),
        server: String(l.server || ''),
        recommended: !!l.recommended,
        pingMs: Number(l.ping_ms) || 0,
        pingError: String(l.ping_error || ''),
      }));
      const settings = await this.request('GET', '/api/settings', null, 8000);
      const proxy = (settings.config && settings.config.proxy) || {};
      const listen = String(proxy.listen || `${HOST}:10810`);
      const port = parseInt(listen.slice(listen.lastIndexOf(':') + 1), 10) || 10810;
      const host = listen.includes(':') ? listen.slice(0, listen.lastIndexOf(':')) || HOST : HOST;
      const country = String(proxy.country || '');
      const locationName = country
        ? ((locations.find((l) => l.code.toLowerCase() === country.toLowerCase()) || {}).name || country)
        : ((locations.find((l) => l.recommended) || {}).name || 'Recommended');

      this.state = {
        ...this.state,
        running: true, error: null,
        phase: String(st.phase || ''), message: branded(st.message || ''), code: String(st.code || ''),
        accounts, locations, selectedCountry: country, locationName,
        socksHost: host, socksPort: port,
        socksUser: String(proxy.username || ''), socksPass: String(proxy.password || ''),
      };
    } catch (e) {
      this.log(`[fox] refresh failed: ${e.message}`);
    }
  }

  // ---------------------------------------------------------------- sign-in

  _parseSignIn(j) {
    return {
      id: String(j.id || ''),
      email: String(j.email || ''),
      step: String(j.step || ''),
      message: branded(j.message || ''),
      error: branded(j.error || ''),
      errorCode: String(j.error_code || ''),
      passwordAccepted: !!j.password_accepted,
      captcha: String(j.captcha || ''),
      accountId: String(j.account_id || ''),
      finished: ['done', 'failed', 'cancelled'].includes(String(j.step || '')),
      needsAnswer: ['need_email_code', 'need_totp', 'need_unblock_code', 'need_captcha'].includes(String(j.step || '')),
    };
  }

  async startSignInAgain(accountId) {
    return this._parseSignIn(await this.request('POST', '/api/signin', { account_id: accountId }));
  }

  async startSignIn(email, password) {
    return this._parseSignIn(await this.request('POST', '/api/signin', { email, password }));
  }

  async answerSignIn(id, value) {
    return this._parseSignIn(await this.request('POST', `/api/signin/${encodeURIComponent(id)}`, { value }));
  }

  async startBrowserSignIn(email, sessionToken) {
    return this._parseSignIn(await this.request('POST', '/api/signin/browser', { email, session_token: sessionToken }));
  }

  async signInState(id) {
    return this._parseSignIn(await this.request('GET', `/api/signin/${encodeURIComponent(id)}`));
  }

  async cancelSignIn(id) {
    try { await this.request('DELETE', `/api/signin/${encodeURIComponent(id)}`); } catch (_) { /* ignore */ }
  }

  async openSignInProxy() {
    try {
      if (!(await this.ensureStarted())) return null;
      const res = await this.request('POST', '/api/signin/browser/proxy', { port: 0 }, 5000);
      return res.address || null;
    } catch (_) { return null; }
  }

  async closeSignInProxy() {
    try { await this.request('DELETE', '/api/signin/browser/proxy'); } catch (_) { /* ignore */ }
  }

  // --------------------------------------------------------- accounts/etc.

  async activateAccount(id) {
    await this.request('POST', `/api/accounts/${encodeURIComponent(id)}/activate`, {});
    await this.refresh();
  }

  async setAccountEnabled(id, enabled) {
    await this.request('POST', `/api/accounts/${encodeURIComponent(id)}/enabled`, { enabled });
    await this.refresh();
  }

  async removeAccount(id) {
    await this.request('DELETE', `/api/accounts/${encodeURIComponent(id)}`);
    await this.refresh();
  }

  async refreshAccount(id) {
    await this.request('POST', `/api/accounts/${encodeURIComponent(id)}/refresh`, {}, 60_000);
    await this.refresh();
  }

  /** Re-reads quotas older than a day (or never read) from Firefox. */
  async refreshStaleQuotas(maxAgeMs = 24 * 60 * 60 * 1000) {
    if (this.refreshStaleBusy || !this.token) return;
    const now = Date.now();
    const stale = (this.state.accounts || []).filter((acc) => {
      const checked = (acc.usage && acc.usage.checkedAt) || '';
      if (!checked) return true;
      const at = Date.parse(checked);
      return !Number.isFinite(at) || now - at > maxAgeMs;
    });
    if (!stale.length) return;
    this.refreshStaleBusy = true;
    let changed = false;
    try {
      for (const acc of stale) {
        try {
          await this.request('POST', `/api/accounts/${encodeURIComponent(acc.id)}/refresh`, {}, 30_000);
          changed = true;
        } catch (_) { /* not entitled / offline: leave figure as unknown */ }
      }
      if (changed) await this.refresh();
    } finally {
      this.refreshStaleBusy = false;
    }
  }

  async setLocation(country) {
    await this.request('POST', '/api/location', { country });
    await this.refresh();
  }

  /** True when the list has no latency figures or the last test is older than 15 min. */
  needsPing(locations, maxAgeMs = 15 * 60 * 1000) {
    if (!locations || !locations.length) return false;
    const hasFigures = locations.some((l) => l.pingMs > 0 || l.pingError);
    if (!hasFigures) return true;
    const last = this.state.lastPingAt || 0;
    return last === 0 || Date.now() - last > maxAgeMs;
  }

  /** Measures latency of every location. Returns false when already running. */
  async testLocations() {
    if (!(await this._alive())) throw new Error('Fox core is not running');
    if (this.state.pinging) return false;
    this.state = { ...this.state, pinging: true };
    try {
      await this.request('POST', '/api/locations/ping', { fresh: true }, 180_000);
      this.state = { ...this.state, lastPingAt: Date.now() };
      await this.refresh();
      return true;
    } finally {
      this.state = { ...this.state, pinging: false };
    }
  }

  // -------------------------------------------------------------- settings

  async coreConfig() {
    if (!(await this._alive())) throw new Error('Fox core is not running');
    const res = await this.request('GET', '/api/settings', null, 8000);
    return res.config || {};
  }

  async saveCoreConfig(config) {
    await this._alive();
    await this.request('PUT', '/api/settings', { config });
    await this.refresh();
  }

  async resetCoreSettings() {
    await this._alive();
    await this.request('POST', '/api/settings/reset', {});
    await this.refresh();
  }

  async logs() {
    if (!(await this._alive())) return [];
    const res = await this.request('GET', '/api/logs?after=0', null, 8000);
    return (res.entries || []).map((e) => ({
      id: Number(e.id) || 0, level: String(e.level || ''), message: branded(e.message || ''),
    }));
  }

  // --------------------------------------------------------------- connect

  async prepareForConnect() {
    if (!(await this.ensureStarted())) {
      throw new Error(this.state.error || 'Fox core did not start');
    }
    await this.refresh();
    if (!this.state.accounts.length) throw new Error('NO_ACCOUNT');
    await this.request('POST', '/api/power', { on: true }, 8000);
    const deadline = Date.now() + 45_000;
    let lastMessage = '';
    while (Date.now() < deadline) {
      await this.refresh();
      const cur = this.state;
      if (cur.phase === 'running' && await this._socksOpen(cur.socksPort)) {
        return {
          host: cur.socksHost, port: cur.socksPort, user: cur.socksUser, pass: cur.socksPass,
          locationName: cur.locationName,
        };
      }
      if (cur.phase === 'error') {
        throw new Error(branded(cur.message) || 'Fox proxy error');
      }
      if (cur.phase === 'waiting' && ['no_accounts', 'no_usable_account'].includes(cur.code)) {
        throw new Error(branded(cur.message) || 'No usable Fox account');
      }
      lastMessage = cur.message;
      await sleep(500);
    }
    throw new Error(branded(lastMessage) || 'Fox proxy did not start in time');
  }

  async powerOff() {
    if (!this.token) return;
    try { await this.request('POST', '/api/power', { on: false }, 5000); } catch (_) { /* ignore */ }
    try { await this.refresh(); } catch (_) { /* ignore */ }
  }

  _socksOpen(port) {
    return new Promise((resolve) => {
      const s = new net.Socket();
      let done = false;
      const finish = (ok) => { if (done) return; done = true; s.destroy(); resolve(ok); };
      s.setTimeout(400, () => finish(false));
      s.once('connect', () => finish(true));
      s.once('error', () => finish(false));
      s.connect(port, HOST);
    });
  }
}

module.exports = { FoxManager, FOX_ID, normalizeStateForRender, withUsageMeta, branded };
