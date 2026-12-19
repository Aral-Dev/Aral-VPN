'use strict';

/**
 * Desktop system-proxy control, following the approach of WhiteVPN-Desktop:
 * point the desktop's own proxy settings at the local Xray SOCKS5 port and
 * put the previous settings back on disconnect.  On Linux both GNOME
 * (gsettings) and KDE (kwriteconfig/kreadconfig) are written when present;
 * bare window managers have no system proxy, and the app says so instead of
 * pretending.
 */

const { execFile } = require('child_process');

const BYPASS = 'localhost,127.0.0.1,::1,192.168.0.0/16,10.0.0.0/8,172.16.0.0/12,*.local';

function run(bin, args, timeout = 3000) {
  return new Promise((resolve, reject) => {
    execFile(bin, args, { timeout }, (err, stdout, stderr) => {
      if (err) reject(new Error(`${bin}: ${String(stderr || err.message).trim()}`));
      else resolve(String(stdout || '').trim());
    });
  });
}

async function has(bin) {
  try { await run('which', [bin], 1000); return true; } catch (_) { return false; }
}

function unquote(v) {
  return String(v || '').trim().replace(/^['"]|['"]$/g, '');
}

// -------------------------------------------------------------------- GNOME

async function gnomeCurrent() {
  const get = async (schema, key) => unquote(await run('gsettings', ['get', schema, key]));
  const mode = await get('org.gnome.system.proxy', 'mode');
  const host = await get('org.gnome.system.proxy.socks', 'host');
  const port = Number(await get('org.gnome.system.proxy.socks', 'port')) || 0;
  const ignore = await get('org.gnome.system.proxy', 'ignore-hosts');
  return { backend: 'gnome', enabled: mode === 'manual', host, port, ignore };
}

async function gnomeApply(host, port) {
  const set = (schema, key, value) => run('gsettings', ['set', schema, key, String(value)]);
  await set('org.gnome.system.proxy', 'mode', 'manual');
  for (const proto of ['http', 'https', 'ftp', 'socks']) {
    await set(`org.gnome.system.proxy.${proto}`, 'host', host);
    await set(`org.gnome.system.proxy.${proto}`, 'port', port);
  }
  await set('org.gnome.system.proxy', 'use-same-proxy', 'true');
  await set('org.gnome.system.proxy', 'ignore-hosts', `['${BYPASS.split(',').join("', '")}']`);
  // Read back: a badge that says "system proxy" must be true.
  const got = await gnomeCurrent();
  if (!(got.enabled && got.port === port && (got.host === host || got.host === 'localhost'))) {
    throw new Error('the desktop did not keep the proxy settings');
  }
}

async function gnomeRestore(prev) {
  if (!prev) return;
  const set = (schema, key, value) => run('gsettings', ['set', schema, key, String(value)]);
  for (const proto of ['http', 'https', 'ftp', 'socks']) {
    const p = (prev.ports && prev.ports[proto]) || { host: '', port: 0 };
    await set(`org.gnome.system.proxy.${proto}`, 'host', p.host || '');
    await set(`org.gnome.system.proxy.${proto}`, 'port', p.port || 0);
  }
  await set('org.gnome.system.proxy', 'ignore-hosts', prev.ignore || "['localhost', '127.0.0.0/8', '::1']");
  await set('org.gnome.system.proxy', 'mode', prev.mode || 'none');
}

async function readGnomeFull() {
  const get = async (schema, key) => unquote(await run('gsettings', ['get', schema, key]));
  const out = { backend: 'gnome', mode: await get('org.gnome.system.proxy', 'mode'), ports: {} };
  for (const proto of ['http', 'https', 'ftp', 'socks']) {
    out.ports[proto] = {
      host: await get(`org.gnome.system.proxy.${proto}`, 'host'),
      port: Number(await get(`org.gnome.system.proxy.${proto}`, 'port')) || 0,
    };
  }
  try { out.ignore = await run('gsettings', ['get', 'org.gnome.system.proxy', 'ignore-hosts']); } catch (_) { /* keep */ }
  return out;
}

// ---------------------------------------------------------------------- KDE

async function kdeTools() {
  if (await has('kwriteconfig6')) return { write: 'kwriteconfig6', read: await has('kreadconfig6') ? 'kreadconfig6' : 'kreadconfig5' };
  if (await has('kwriteconfig5')) return { write: 'kwriteconfig5', read: await has('kreadconfig5') ? 'kreadconfig5' : null };
  return null;
}

async function kdeRead(tools, key) {
  if (!tools.read) return '';
  try {
    return await run(tools.read, ['--file', 'kioslaverc', '--group', 'Proxy Settings', '--key', key]);
  } catch (_) { return ''; }
}

async function kdeApply(tools, host, port) {
  const write = (key, value) => run(tools.write, ['--file', 'kioslaverc', '--group', 'Proxy Settings', '--key', key, String(value)]);
  // 1 = manual proxy; 2 = PAC; 0 = no proxy.
  await write('ProxyType', '1');
  await write('httpProxy', `http://${host}:${port}`);
  await write('httpsProxy', `http://${host}:${port}`);
  await write('socksProxy', `socks://${host}:${port}`);
  await write('ftpProxy', `http://${host}:${port}`);
  await write('NoProxyFor', BYPASS.replace(/,/g, ','));
}

async function kdeBackup(tools) {
  const keys = ['ProxyType', 'httpProxy', 'httpsProxy', 'socksProxy', 'ftpProxy', 'NoProxyFor'];
  const out = { backend: 'kde', values: {} };
  for (const k of keys) out.values[k] = await kdeRead(tools, k);
  return out;
}

async function kdeRestore(tools, prev) {
  if (!prev || !prev.values) return;
  for (const [k, v] of Object.entries(prev.values)) {
    await run(tools.write, ['--file', 'kioslaverc', '--group', 'Proxy Settings', '--key', k, String(v)]);
  }
}

// ------------------------------------------------------------------ Windows

async function windowsApply(host, port) {
  const key = 'HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Internet Settings';
  await run('reg', ['add', key, '/v', 'ProxyEnable', '/t', 'REG_DWORD', '/d', '1', '/f']);
  await run('reg', ['add', key, '/v', 'ProxyServer', '/t', 'REG_SZ', '/d', `socks=${host}:${port}`, '/f']);
  await run('reg', ['add', key, '/v', 'ProxyOverride', '/t', 'REG_SZ', '/d', '<local>', '/f']);
}

async function windowsBackup() {
  const key = 'HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Internet Settings';
  const query = async (name) => {
    try {
      const out = await run('reg', ['query', key, '/v', name]);
      const m = new RegExp(`${name}\\s+REG_\\w+\\s+(.+)`).exec(out);
      return m ? m[1].trim() : '';
    } catch (_) { return ''; }
  };
  return { backend: 'windows', enable: await query('ProxyEnable'), server: await query('ProxyServer'), override: await query('ProxyOverride') };
}

async function windowsRestore(prev) {
  if (!prev) return;
  const key = 'HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Internet Settings';
  try {
    await run('reg', ['add', key, '/v', 'ProxyEnable', '/t', 'REG_DWORD', '/d', prev.enable === '0x1' ? '1' : '0', '/f']);
    if (prev.server) await run('reg', ['add', key, '/v', 'ProxyServer', '/t', 'REG_SZ', '/d', prev.server, '/f']);
    if (prev.override) await run('reg', ['add', key, '/v', 'ProxyOverride', '/t', 'REG_SZ', '/d', prev.override, '/f']);
  } catch (_) { /* ignore */ }
}

// --------------------------------------------------------------------- macOS

async function macServices() {
  try {
    const out = await run('networksetup', ['-listallnetworkservices']);
    return out.split(/\r?\n/).slice(1).map((s) => s.trim()).filter((s) => s && !s.startsWith('*'));
  } catch (_) { return []; }
}

async function macApply(host, port) {
  const services = await macServices();
  if (!services.length) throw new Error('no network service found');
  for (const s of services) {
    await run('networksetup', ['-setsocksfirewallproxy', s, host, String(port)]);
    await run('networksetup', ['-setsocksfirewallproxystate', s, 'on']);
  }
}

async function macBackup() {
  return { backend: 'macos', services: await macServices() };
}

async function macRestore(prev) {
  for (const s of (prev && prev.services) || []) {
    try { await run('networksetup', ['-setsocksfirewallproxystate', s, 'off']); } catch (_) { /* ignore */ }
  }
}

// ------------------------------------------------------------------ public

/** What this machine supports: { supported, backends[] }. */
async function capability() {
  if (process.platform === 'linux') {
    const backends = [];
    if (await has('gsettings')) backends.push('gnome');
    const kde = await kdeTools();
    if (kde) backends.push('kde');
    return { supported: backends.length > 0, backends, hint: backends.length ? '' : 'gsettings یا KDE در این محیط پیدا نشد' };
  }
  if (process.platform === 'win32') return { supported: true, backends: ['windows'], hint: '' };
  if (process.platform === 'darwin') {
    const services = await macServices();
    return { supported: services.length > 0, backends: ['macos'], hint: services.length ? '' : 'networksetup پیدا نشد' };
  }
  return { supported: false, backends: [], hint: '' };
}

/** Backup every available desktop backend before pointing it at host:port. */
async function apply(host, port) {
  const backups = [];
  if (process.platform === 'linux') {
    if (await has('gsettings')) {
      backups.push(await readGnomeFull());
      const last = backups.length - 1;
      // Store after applying too, so a partial failure never loses the backup.
      const backup = backups[last];
      try {
        await gnomeApply(host, port);
      } catch (e) {
        backups[last] = { ...backup, failed: true };
        throw Object.assign(e, { backups });
      }
    }
    const kde = await kdeTools();
    if (kde) {
      backups.push(await kdeBackup(kde));
      try { await kdeApply(kde, host, port); } catch (e) { backups[backups.length - 1].failed = true; throw Object.assign(e, { backups }); }
    }
    if (!backups.length) {
      throw new Error('system proxy needs GNOME gsettings or KDE (kwriteconfig)');
    }
  } else if (process.platform === 'win32') {
    backups.push(await windowsBackup());
    await windowsApply(host, port);
  } else if (process.platform === 'darwin') {
    backups.push(await macBackup());
    await macApply(host, port);
  } else {
    throw new Error('system proxy is not supported on this system');
  }
  return backups;
}

/** Puts every backend back exactly as it was before connect. */
async function restore(backups) {
  if (!Array.isArray(backups)) return;
  for (const b of backups) {
    try {
      if (b.backend === 'gnome') await gnomeRestore(b);
      else if (b.backend === 'kde') {
        const kde = await kdeTools();
        if (kde) await kdeRestore(kde, b);
      } else if (b.backend === 'windows') await windowsRestore(b);
      else if (b.backend === 'macos') await macRestore(b);
    } catch (_) { /* best effort: keep restoring the other backends */ }
  }
}

module.exports = { apply, restore, capability, BYPASS };
