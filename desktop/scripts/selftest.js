'use strict';

/**
 * Backend self-test for ARAL VPN Desktop.
 * Runs without Electron: parser, config builder, store, FOX normalisation,
 * and a real Xray end-to-end test against a local VLESS server.
 *
 *   node scripts/selftest.js
 */

const fs = require('fs');
const os = require('os');
const path = require('path');
const http = require('http');
const net = require('net');
const { spawn } = require('child_process');

const { parseShareLink, toShareLink, parseSubscriptionBody } = require('../src/parser');
const { buildRuntimeConfig } = require('../src/xray-config');
const { Store } = require('../src/store');
const { normalizeStateForRender } = require('../src/fox');
const { XrayCore, freePort, portOpen, httpViaSocks, socksConnect } = require('../src/xray');
const sysproxy = require('../src/sysproxy');

let passed = 0;
let failed = 0;
function ok(cond, name, extra) {
  if (cond) { passed++; console.log(`  PASS  ${name}`); }
  else { failed++; console.log(`  FAIL  ${name}${extra ? ` — ${extra}` : ''}`); }
}
function section(t) { console.log(`\n== ${t}`); }
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

async function main() {
  const tmp = fs.mkdtempSync(path.join(os.tmpdir(), 'aral-selftest-'));
  const cleanup = [];

  /* ------------------------------------------------------------- parser */
  section('parser');
  const vless = parseShareLink('vless://11111111-2222-3333-4444-555555555555@de.example.com:443?type=ws&security=tls&sni=de.example.com&path=%2Fws&host=cdn.example.com#DE-1');
  ok(vless && vless.protocol === 'vless', 'vless link parsed');
  ok(vless && vless.uuid === '11111111-2222-3333-4444-555555555555' && vless.address === 'de.example.com' && vless.port === 443, 'vless fields');
  ok(vless && vless.network === 'ws' && vless.tls === 'tls' && vless.sni === 'de.example.com' && vless.path === '/ws' && vless.host === 'cdn.example.com', 'vless transport/tls params');
  ok(vless && vless.name === 'DE-1', 'vless name from fragment');
  const back = toShareLink(vless);
  ok(typeof back === 'string' && back.startsWith('vless://'), 'toShareLink returns vless link');
  const round = parseShareLink(back);
  ok(round && round.address === vless.address && round.port === vless.port && round.uuid === vless.uuid && round.path === '/ws', 'toShareLink round-trip');

  const trojan = parseShareLink('trojan://mypass@tr.example.com:8443?security=tls&sni=tr.example.com#TR');
  ok(trojan && trojan.protocol === 'trojan' && trojan.password === 'mypass' && trojan.port === 8443, 'trojan link parsed');

  const vmessObj = { v: '2', ps: 'US-1', add: 'us.example.com', port: '8080', id: '11111111-2222-3333-4444-555555555555', aid: '0', scy: 'auto', net: 'ws', type: 'none', host: 'us.example.com', path: '/vm', tls: 'tls', sni: 'us.example.com' };
  const vmessLink = 'vmess://' + Buffer.from(JSON.stringify(vmessObj)).toString('base64');
  const vmess = parseShareLink(vmessLink);
  ok(vmess && vmess.protocol === 'vmess' && vmess.address === 'us.example.com' && vmess.port === 8080 && vmess.network === 'ws' && vmess.tls === 'tls', 'vmess link parsed');

  const ss = parseShareLink('ss://' + Buffer.from('aes-256-gcm:secret').toString('base64') + '@ss.example.com:8388#SS');
  ok(ss && ss.protocol === 'ss' && ss.address === 'ss.example.com' && ss.port === 8388, 'ss link parsed');

  const body = Buffer.from([vmessLink, 'vless://11111111-2222-3333-4444-555555555555@de.example.com:443?security=none&type=tcp#SUB'].join('\n')).toString('base64');
  const parsedBody = parseSubscriptionBody(body);
  ok(Array.isArray(parsedBody) && parsedBody.length === 2, 'base64 subscription body parsed (2 links)');

  /* -------------------------------------------------------- xray config */
  section('xray config');
  const settings = { socksPort: 10808, testUrl: 'http://127.0.0.1:9/', remoteDns: '1.1.1.1', bypassLan: true };
  const cfg = buildRuntimeConfig(vless, settings, { socksPort: 21080, httpPort: 21081, apiPort: 21083 });
  const socksIn = (cfg.inbounds || []).find((i) => i.protocol === 'socks');
  const httpIn = (cfg.inbounds || []).find((i) => i.protocol === 'http');
  const apiIn = (cfg.inbounds || []).find((i) => i.tag === 'api');
  const proxyOut = (cfg.outbounds || []).find((o) => o.tag === 'proxy');
  ok(socksIn && socksIn.port === 21080 && socksIn.listen === '127.0.0.1', 'socks inbound on loopback');
  ok(httpIn && httpIn.port === 21081, 'http inbound');
  ok(apiIn && apiIn.port === 21083, 'api inbound');
  ok(proxyOut && proxyOut.protocol === 'vless' && proxyOut.settings.address === 'de.example.com' && proxyOut.settings.port === 443 && proxyOut.settings.id === vless.uuid, 'vless outbound built');
  ok(proxyOut && proxyOut.streamSettings.network === 'ws' && proxyOut.streamSettings.security === 'tls', 'stream settings');
  ok((cfg.routing && cfg.routing.rules || []).some((r) => r.outboundTag === 'direct' && Array.isArray(r.ip) && r.ip.includes('192.168.0.0/16')), 'LAN bypass inline rule');
  ok(cfg.stats && cfg.api && cfg.api.services && cfg.api.services.includes('StatsService'), 'stats + api enabled');

  const foxProfile = { protocol: 'fox', address: '127.0.0.1', port: 10810, uuid: 'u1', password: 'p1', name: 'Fox' };
  const foxCfg = buildRuntimeConfig(foxProfile, settings, { socksPort: 21180, httpPort: 21181, apiPort: 21183 });
  const foxOut = (foxCfg.outbounds || []).find((o) => o.tag === 'proxy');
  ok(foxOut && foxOut.protocol === 'socks' && foxOut.settings.servers && foxOut.settings.servers[0].address === '127.0.0.1' && foxOut.settings.servers[0].port === 10810, 'fox outbound built');
  ok(foxOut && foxOut.settings.servers[0].users && foxOut.settings.servers[0].users[0].user === 'u1' && foxOut.settings.servers[0].users[0].pass === 'p1', 'fox socks auth built');

  /* ---------------------------------------------------------------- store */
  section('store');
  const dataDir = path.join(tmp, 'data');
  const store = new Store(dataDir);
  ok(store.settings.socksPort === 10808 && store.settings.darkTheme === true, 'default settings');
  ok(store.settings.bypassLan === true && store.settings.autoSyncSubs === true, 'default toggle values');
  store.addUsage(1000, 5000);
  const ul = store.usageList();
  ok(ul.length === 1 && ul[0].up === 1000 && ul[0].down === 5000, 'usage recorded and listed');
  const before = store.allProfiles().length;
  store.data.manualProfiles.push({ id: 'x1', name: 'Manual', protocol: 'vless', address: 'a.b', port: 443, source: 'manual', groupName: '' });
  ok(store.allProfiles().length === before + 1, 'manual profile listed');
  store.save();
  const store2 = new Store(dataDir);
  ok(store2.usageList().length === 1 && store2.allProfiles().some((p) => p.id === 'x1'), 'store persists to disk');

  /* --------------------------------------------------------------- fox norm */
  section('fox state');
  const norm = normalizeStateForRender({
    accounts: [{ id: 'a', usage: { unlimited: false, limitBytes: 1000, remainingBytes: 250, resetAt: '', checkedAt: '' } }, { id: 'b', usage: { unlimited: true, limitBytes: 0, remainingBytes: 0 } }, { id: 'c', usage: null }],
  });
  ok(norm.accounts[0].usage.usedBytes === 750 && Math.abs(norm.accounts[0].usage.usedPercent - 75) < 0.001, 'usedBytes/usedPercent computed');
  ok(norm.accounts[1].usage.usedBytes === 0 && norm.accounts[2].usage === null, 'unlimited and null usage untouched');

  /* ------------------------------------------------------------- sysproxy */
  section('system proxy');
  const cap = await sysproxy.capability();
  ok(cap && typeof cap.supported === 'boolean' && Array.isArray(cap.backends), 'capability() returns an object', JSON.stringify(cap));
  console.log(`  info  system proxy: supported=${cap.supported}${cap.hint ? ` (${cap.hint})` : ''}`);

  /* ----------------------------------------------------- xray end-to-end */
  section('xray runtime (local VLESS server)');
  const xrayBin = path.join(__dirname, '..', 'bin', 'linux', 'xray');
  if (!fs.existsSync(xrayBin)) {
    ok(false, 'xray binary exists', xrayBin);
    console.log('  SKIP  xray runtime tests (run npm run fetch-cores first)');
  } else {
    const UUID = '11111111-2222-3333-4444-555555555555';
    const serverPort = await freePort(0);
    // Note: Xray 26 blocks private/loopback targets in the default freedom outbound
    // (anti-SSRF finalrule), so the end-to-end check uses a real public HTTP URL.
    const testUrl = 'http://example.com/';

    const serverCfg = {
      log: { loglevel: 'warning' },
      inbounds: [{ listen: '127.0.0.1', port: serverPort, protocol: 'vless', settings: { clients: [{ id: UUID }], decryption: 'none' } }],
      outbounds: [{ protocol: 'freedom', tag: 'direct' }],
    };
    const serverCfgPath = path.join(tmp, 'server.json');
    fs.writeFileSync(serverCfgPath, JSON.stringify(serverCfg));
    const serverProc = spawn(xrayBin, ['run', '-c', serverCfgPath], { stdio: ['ignore', 'pipe', 'pipe'] });
    cleanup.push(() => { try { serverProc.kill('SIGTERM'); } catch (_) {} });
    let serverUp = false;
    for (let i = 0; i < 50; i++) { if (await portOpen('127.0.0.1', serverPort, 150)) { serverUp = true; break; } await sleep(120); }
    ok(serverUp, 'local VLESS server started');

    const profile = { id: 'test1', name: 'Local VLESS', protocol: 'vless', address: '127.0.0.1', port: serverPort, uuid: UUID, security: 'none', network: 'tcp', tls: 'none', flow: '' };
    const workDir = path.join(tmp, 'xray-work');
    const xray = new XrayCore({ binPath: xrayBin, workDir });
    cleanup.push(() => xray.stop().catch(() => {}));

    const testSettings = { socksPort: 0, testUrl, remoteDns: '1.1.1.1', bypassLan: false };
    const ms = await xray.measureDelay(profile, testSettings, testSettings.testUrl);
    ok(typeof ms === 'number' && ms >= 0 && ms < 9000, 'measureDelay through VLESS server', `ms=${ms}`);

    let ports = null;
    try {
      ports = await xray.start(profile, testSettings, { socksPort: 0 });
    } catch (e) {
      ok(false, 'xray.start()', e.message);
    }
    if (ports) {
      ok(ports.socksPort > 0 && ports.httpPort > 0 && ports.apiPort > 0, 'start() returns socks/http/api ports', JSON.stringify(ports));
      const viaHttp = await httpViaSocks({ host: '127.0.0.1', port: ports.socksPort }, testSettings.testUrl).catch((e) => { ok(false, 'HTTP via SOCKS tunnel', e.message); return null; });
      ok(typeof viaHttp === 'number' && viaHttp >= 0, 'HTTP request via SOCKS tunnel reached target', `ms=${viaHttp}`);
      // Direct socket tunnel check (SOCKS connect reply handling).
      const sock = await socksConnect('127.0.0.1', ports.socksPort, 'example.com', 80).catch(() => null);
      ok(!!sock, 'socksConnect opens a tunnel');
      if (sock) sock.destroy();
      await sleep(300);
      const stat = await xray.queryTraffic();
      ok(stat && stat.down > 0 && stat.up >= 0, 'queryTraffic reports bytes through proxy', JSON.stringify(stat));
      await xray.stop();
      ok(!xray.running, 'xray.stop() stops the process');
    }
  }

  /* ------------------------------------------------- desktopsService smoke */
  section('DesktopService smoke');
  try {
    const { DesktopService } = require('../src/service');
    const svcDir = path.join(tmp, 'svc');
    const svc = new DesktopService({
      dataDir: svcDir, xrayBin: '/nonexistent/xray', foxBin: '/nonexistent/fox-core', version: '2.9.0',
      saveFile: async () => false, openExternal: () => {},
    });
    cleanup.push(() => svc.dispose().catch(() => {}));
    await sleep(600);
    const snap = svc.snapshot();
    const keys = ['version', 'platform', 'settings', 'subs', 'profiles', 'selectedId', 'selectedProfile', 'connState', 'timerSeconds', 'upSpeed', 'downSpeed', 'speedHistory', 'pings', 'pingAllRunning', 'pingingSubName', 'pingProgress', 'sitePings', 'sitePingRunning', 'fastestRunning', 'syncingSubs', 'syncingSubName', 'syncingPublic', 'sortedGroups', 'countryCodes', 'usage', 'fox', 'systemProxy', 'logs', 'publicSubName'];
    const missing = keys.filter((k) => !(k in snap));
    ok(missing.length === 0, 'snapshot has all renderer fields', `missing=${missing.join(',')}`);
    ok(snap.fox && typeof snap.fox === 'object' && Array.isArray(snap.fox.accounts) && Array.isArray(snap.fox.locations), 'fox state shape present');
    ok(snap.version === '2.9.0' && snap.connState === 'DISCONNECTED', 'initial state values');
    // Basic action smoke (non-network).
    svc.toggleTheme();
    ok(svc.store.settings.darkTheme === false, 'toggleTheme action');
    svc.setBypassLan(false);
    ok(svc.store.settings.bypassLan === false, 'setBypassLan action');
    const link = svc.profileShareLink('nope');
    ok(link === null, 'profileShareLink for unknown id is null');
    ok(await svc.action('profileShareLink', ['nope']) === null, 'action dispatcher works');
    let threw = false;
    try { await svc.action('_private'); } catch (_) { threw = true; }
    ok(threw, 'private methods are blocked');
  } catch (e) {
    ok(false, 'DesktopService smoke', e.stack || e.message);
  }

  // Cleanup
  for (const fn of cleanup.reverse()) { try { await fn(); } catch (_) {} }
  try { fs.rmSync(tmp, { recursive: true, force: true }); } catch (_) {}

  console.log(`\n${passed} passed, ${failed} failed`);
  process.exit(failed ? 1 : 0);
}

main().catch((e) => { console.error('selftest crashed:', e); process.exit(2); });
