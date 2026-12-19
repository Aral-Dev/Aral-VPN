'use strict';

/**
 * JSON state store for the desktop app (settings, subscriptions, profiles,
 * traffic history, geo cache and the system-proxy backup).  One file,
 * `<userData>/state.json`, written atomically.
 */

const fs = require('fs');
const path = require('path');

const DEFAULT_SETTINGS = {
  socksPort: 10808,
  testUrl: 'https://www.gstatic.com/generate_204',
  autoConnect: false,           // desktop: connect when the app opens
  remoteDns: '1.1.1.1',
  bypassLan: true,
  darkTheme: true,
  autoSyncSubs: true,
  applySystemProxy: true,
};

const DEFAULT_STATE = {
  settings: { ...DEFAULT_SETTINGS },
  subs: [],
  subProfiles: [],
  manualProfiles: [],
  selectedId: null,
  usageDays: {},
  geoCache: {},
  sysProxyBackup: null,
};

class Store {
  constructor(dataDir) {
    this.dir = dataDir;
    this.file = path.join(dataDir, 'state.json');
    this.data = JSON.parse(JSON.stringify(DEFAULT_STATE));
    this._load();
  }

  _load() {
    try {
      fs.mkdirSync(this.dir, { recursive: true });
      if (fs.existsSync(this.file)) {
        const raw = JSON.parse(fs.readFileSync(this.file, 'utf8')) || {};
        this.data = {
          ...JSON.parse(JSON.stringify(DEFAULT_STATE)),
          ...raw,
          settings: { ...DEFAULT_SETTINGS, ...(raw.settings || {}) },
        };
        if (!Array.isArray(this.data.subs)) this.data.subs = [];
        if (!Array.isArray(this.data.subProfiles)) this.data.subProfiles = [];
        if (!Array.isArray(this.data.manualProfiles)) this.data.manualProfiles = [];
        if (!this.data.usageDays || typeof this.data.usageDays !== 'object') this.data.usageDays = {};
        if (!this.data.geoCache || typeof this.data.geoCache !== 'object') this.data.geoCache = {};
      } else {
        this.save();
      }
    } catch (_) {
      this.data = JSON.parse(JSON.stringify(DEFAULT_STATE));
    }
  }

  save() {
    try {
      fs.mkdirSync(this.dir, { recursive: true });
      const tmp = `${this.file}.tmp`;
      fs.writeFileSync(tmp, JSON.stringify(this.data, null, 2), { mode: 0o600 });
      fs.renameSync(tmp, this.file);
    } catch (e) {
      // Never crash the app for a failed state write; the error is logged by the caller.
      this.lastError = e;
    }
  }

  get settings() { return this.data.settings; }
  get subs() { return this.data.subs; }
  get usageDays() { return this.data.usageDays; }
  get geoCache() { return this.data.geoCache; }

  /** All user profiles, subscription configs first then manual configs (no Fox). */
  allProfiles() {
    const seen = new Set();
    const out = [];
    for (const p of [...this.data.subProfiles, ...this.data.manualProfiles]) {
      if (!p || !p.id || !p.address || !(p.port >= 1 && p.port <= 65535)) continue;
      if (seen.has(p.id)) continue;
      seen.add(p.id);
      out.push(p);
    }
    return out;
  }

  addUsage(up, down, date = new Date()) {
    if (!(up > 0) && !(down > 0)) return;
    const y = date.getFullYear();
    const m = String(date.getMonth() + 1).padStart(2, '0');
    const d = String(date.getDate()).padStart(2, '0');
    const key = `${y}-${m}-${d}`;
    const cur = this.data.usageDays[key] || { up: 0, down: 0 };
    cur.up = (Number(cur.up) || 0) + Math.max(0, Math.round(up));
    cur.down = (Number(cur.down) || 0) + Math.max(0, Math.round(down));
    this.data.usageDays[key] = cur;
    const keys = Object.keys(this.data.usageDays).sort();
    while (keys.length > 120) {
      delete this.data.usageDays[keys.shift()];
    }
  }

  usageList() {
    return Object.entries(this.data.usageDays)
      .map(([date, v]) => ({ date, up: Number(v.up) || 0, down: Number(v.down) || 0 }))
      .sort((a, b) => a.date.localeCompare(b.date));
  }
}

module.exports = { Store, DEFAULT_SETTINGS };
