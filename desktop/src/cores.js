'use strict';

/**
 * Core binaries (xray + fox-core) are kept in the source repository under
 * desktop/bin/linux (each is below GitHub's file-size limit) instead of inside
 * the install packages, which keeps every package under 100 MB. On first run
 * the app installs the cores into <userData>/bin, copying them from a bundled
 * location when present (development builds) or downloading them from the
 * repository (packaged builds). Every downloaded/copied file is checked
 * against its SHA-256 before it is used.
 */

const fs = require('fs');
const path = require('path');
const http = require('http');
const https = require('https');
const crypto = require('crypto');

const CORES_REPO_BASE = 'https://raw.githubusercontent.com/Aral-Dev/Aral-VPN/main/desktop/bin';
const REPO_DIRS = { linux: 'linux', win32: 'win' };

const CORES = {
  linux: {
    xray: { size: 35434620, sha256: 'e87bce586acdb9136aa5b1f1d9c8db9f1ea1d145b6d86368c7f6f662f9f6a66d' },
    'fox-core': { size: 17797280, sha256: 'acb2aa7ec85d1827579411158c910aec5541795be6ac0800fb6c687cc460f55a' },
  },
  win32: {
    'xray.exe': { size: 34864640, sha256: '1ca7a2cf61ba2c5d20b21a80d405b57933939751081cb289f07bd8ddf7cc3185' },
    'fox-core.exe': { size: 15421952, sha256: 'c18ad66a9a64f5bd9f4e7653fe5b5e9249d9cee42d9f4b0f8472f7a9d7f90a23' },
    // WARP engine used by the FOX core on Windows (same release as fox-core)
    'aether.exe': { size: 13920768, sha256: 'ba1b070bb6bd7bae8d65349a6e2ebb317b570f6753b1b9189d9ac7e45001c1ad' },
  },
};

function coresForPlatform(platform) {
  return CORES[platform] || CORES.linux;
}

function defaultBaseUrl(platform) {
  return `${CORES_REPO_BASE}/${REPO_DIRS[platform] || 'linux'}`;
}

function sha256File(file) {
  return new Promise((resolve, reject) => {
    const h = crypto.createHash('sha256');
    const s = fs.createReadStream(file);
    s.on('error', reject);
    s.on('data', (c) => h.update(c));
    s.on('end', () => resolve(h.digest('hex')));
  });
}

function sizeOf(file) {
  try { return fs.statSync(file).size; } catch (_) { return -1; }
}

function makeExecutable(file) {
  try { fs.chmodSync(file, 0o755); } catch (_) { /* windows */ }
}

function request(url, dest, onProgress, redirectsLeft = 5) {
  return new Promise((resolve, reject) => {
    let parsed;
    try { parsed = new URL(url); } catch (e) { reject(e); return; }
    const mod = parsed.protocol === 'https:' ? https : http;
    const req = mod.get(parsed, { headers: { 'User-Agent': 'ARAL-VPN-Desktop' }, timeout: 120000 }, (res) => {
      const code = res.statusCode || 0;
      if (code >= 300 && code < 400 && res.headers.location) {
        res.resume();
        if (redirectsLeft <= 0) { reject(new Error('too many redirects')); return; }
        const next = new URL(res.headers.location, parsed).toString();
        request(next, dest, onProgress, redirectsLeft - 1).then(resolve, reject);
        return;
      }
      if (code !== 200) {
        res.resume();
        reject(new Error(`HTTP ${code}`));
        return;
      }
      const total = Number(res.headers['content-length']) || 0;
      let got = 0;
      const out = fs.createWriteStream(dest);
      let failed = false;
      const fail = (e) => { if (failed) return; failed = true; try { out.destroy(); } catch (_) { /* ignore */ } reject(e); };
      res.on('data', (chunk) => {
        got += chunk.length;
        if (onProgress) { try { onProgress(got, total); } catch (_) { /* ignore */ } }
      });
      res.on('error', fail);
      out.on('error', fail);
      out.on('finish', () => { out.close(() => { if (!failed) resolve(); }); });
      res.pipe(out);
    });
    req.on('timeout', () => req.destroy(new Error('timeout')));
    req.on('error', reject);
  });
}

/**
 * Makes sure every core exists in [binDir].
 * Options: binDir, fallbackDirs[], baseUrl, log, onProgress(name, got, total), cores (for tests).
 * Resolves { ok, installed[], missing[], error? }.
 */
async function ensureCores({ binDir, fallbackDirs = [], platform = process.platform, baseUrl, log = () => {}, onProgress = () => {}, cores } = {}) {
  const manifest = cores || coresForPlatform(platform);
  const sourceBase = baseUrl || defaultBaseUrl(platform);
  fs.mkdirSync(binDir, { recursive: true });
  const installed = [];
  const missing = [];
  let lastError = '';
  for (const name of Object.keys(manifest)) {
    const meta = manifest[name];
    const target = path.join(binDir, name);
    // Already installed with the right size: keep it.
    if (sizeOf(target) === meta.size) { makeExecutable(target); continue; }
    // Try local fallback first (copies from the repository checkout in dev builds).
    let copied = false;
    for (const dir of fallbackDirs) {
      if (!dir) continue;
      const src = path.join(dir, name);
      if (path.resolve(src) === path.resolve(target)) continue;
      if (sizeOf(src) !== meta.size) continue;
      try {
        const hash = await sha256File(src);
        if (hash !== meta.sha256) { log(`[cores] ${name} at ${src} failed checksum, ignoring`); continue; }
        const tmpCopy = `${target}.copy`;
        fs.copyFileSync(src, tmpCopy);
        makeExecutable(tmpCopy);
        fs.renameSync(tmpCopy, target);
        makeExecutable(target);
        copied = true;
        installed.push(name);
        log(`[cores] installed ${name} from ${src}`);
        break;
      } catch (e) {
        log(`[cores] could not copy ${name} from ${src}: ${e.message}`);
      }
    }
    if (copied) continue;
    // Download from the repository.
    const url = `${String(sourceBase).replace(/\/$/, '')}/${name}`;
    const tmp = `${target}.download`;
    try {
      try { fs.unlinkSync(tmp); } catch (_) { /* ignore */ }
      log(`[cores] downloading ${name} from ${url}`);
      await request(url, tmp, (got, total) => onProgress(name, got, total));
      const hash = await sha256File(tmp);
      if (hash !== meta.sha256 || sizeOf(tmp) !== meta.size) {
        throw new Error(`checksum mismatch for ${name}`);
      }
      makeExecutable(tmp);
      fs.renameSync(tmp, target);
      makeExecutable(target);
      installed.push(name);
      log(`[cores] installed ${name}`);
    } catch (e) {
      lastError = e.message || String(e);
      missing.push(name);
      log(`[cores] failed to install ${name}: ${lastError}`);
      try { fs.unlinkSync(tmp); } catch (_) { /* ignore */ }
    }
  }
  return { ok: missing.length === 0, installed, missing, error: lastError };
}

module.exports = { ensureCores, CORES, CORES_REPO_BASE, coresForPlatform, defaultBaseUrl, sha256File };
