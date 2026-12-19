'use strict';

/**
 * Xray-core process management for the desktop app.
 *
 * - Runs the bundled Xray binary as a child process (proxy-mode, no TUN).
 * - Measures real delay by starting a short-lived Xray instance on a free
 *   loopback port and sending one HTTP request through its SOCKS5 inbound.
 * - Reads live uplink/downlink counters from Xray's StatsService (`xray api
 *   statsquery`), which is how the home graph and usage tab get real traffic.
 */

const fs = require('fs');
const path = require('path');
const net = require('net');
const tls = require('tls');
const { spawn, execFile } = require('child_process');
const { buildProxyOnlyConfig, isProtocolSupported } = require('./xray-config');

const PING_TESTING = -2;
const PING_FAIL = -1;

/** Port that is free on loopback right now (or the fallback). */
function freePort(preferred = 0) {
  return new Promise((resolve) => {
    const srv = net.createServer();
    srv.unref();
    srv.on('error', () => {
      // Preferred port is busy: ask the OS for any free one.
      const any = net.createServer();
      any.unref();
      any.on('error', () => resolve(preferred || 0));
      any.listen(0, '127.0.0.1', () => {
        const p = any.address().port;
        any.close(() => resolve(p));
      });
    });
    srv.listen(preferred || 0, '127.0.0.1', () => {
      const p = srv.address().port;
      srv.close(() => resolve(p));
    });
  });
}

function portOpen(host, port, timeoutMs = 500) {
  return new Promise((resolve) => {
    const sock = new net.Socket();
    let done = false;
    const finish = (ok) => {
      if (done) return;
      done = true;
      sock.destroy();
      resolve(ok);
    };
    sock.setTimeout(timeoutMs);
    sock.once('connect', () => finish(true));
    sock.once('timeout', () => finish(false));
    sock.once('error', () => finish(false));
    sock.connect(port, host);
  });
}

/** Minimal SOCKS5 client (no auth or user/pass) that opens a TCP tunnel. */
function socksConnect(proxyHost, proxyPort, destHost, destPort, user = '', pass = '', timeoutMs = 9000) {
  return new Promise((resolve, reject) => {
    const sock = new net.Socket();
    let settled = false;
    const fail = (err) => {
      if (settled) return;
      settled = true;
      sock.destroy();
      reject(err instanceof Error ? err : new Error(String(err)));
    };
    sock.setTimeout(timeoutMs, () => fail(new Error('timeout')));
    sock.once('error', fail);
    sock.once('connect', () => {
      const auth = !!user;
      sock.write(Buffer.from(auth ? [0x05, 0x02, 0x00, 0x02] : [0x05, 0x01, 0x00]));
      let stage = 'greeting';
      let connectBuf = Buffer.alloc(0);

      const onData = (chunk) => {
        try {
          if (stage === 'greeting') {
            if (chunk.length < 2 || chunk[0] !== 0x05) return fail(new Error('bad socks reply'));
            const method = chunk[1];
            if (method === 0x02) {
              if (!auth) return fail(new Error('socks auth required'));
              const u = Buffer.from(user);
              const p = Buffer.from(pass);
              const buf = Buffer.concat([Buffer.from([0x01, u.length]), u, Buffer.from([p.length]), p]);
              sock.write(buf);
              stage = 'auth';
            } else if (method === 0x00) {
              sendConnect();
            } else {
              return fail(new Error('socks method rejected'));
            }
          } else if (stage === 'auth') {
            if (chunk.length < 2 || chunk[1] !== 0x00) return fail(new Error('socks auth failed'));
            sendConnect();
          } else if (stage === 'connect') {
            connectBuf = Buffer.concat([connectBuf, chunk]);
            if (connectBuf.length < 2 || connectBuf[1] !== 0x00) return fail(new Error(`socks connect failed (${connectBuf[1]})`));
            // Reply length depends on the bound address type; wait for the full header if split.
            let need = 4;
            if (connectBuf.length >= 4) {
              if (connectBuf[3] === 0x01) need = 4 + 4 + 2;
              else if (connectBuf[3] === 0x04) need = 4 + 16 + 2;
              else if (connectBuf[3] === 0x03) need = 4 + 1 + connectBuf[4] + 2;
            }
            if (connectBuf.length < need) return;
            sock.removeListener('data', onData);
            settled = true;
            sock.setTimeout(0);
            resolve(sock);
          }
        } catch (e) {
          fail(e);
        }
      };

      const sendConnect = () => {
        stage = 'connect';
        let addr;
        if (net.isIPv4(destHost)) {
          addr = Buffer.from([0x01, ...destHost.split('.').map(Number)]);
        } else if (net.isIPv6(destHost)) {
          // IPv6 literal: encode as domain to keep the client small.
          const d = Buffer.from(destHost);
          addr = Buffer.concat([Buffer.from([0x03, d.length]), d]);
        } else {
          const d = Buffer.from(destHost);
          addr = Buffer.concat([Buffer.from([0x03, d.length]), d]);
        }
        const portBuf = Buffer.alloc(2);
        portBuf.writeUInt16BE(destPort, 0);
        sock.write(Buffer.concat([Buffer.from([0x05, 0x01, 0x00]), addr, portBuf]));
      };

      sock.on('data', onData);
    });
    sock.connect(proxyPort, proxyHost);
  });
}

/** HTTP(S) GET through a SOCKS5 proxy; resolves when the first response byte arrives. */
async function httpViaSocks(proxy, url, timeoutMs = 9000) {
  const u = new URL(url);
  const targetPort = Number(u.port) || (u.protocol === 'https:' ? 443 : 80);
  const host = u.hostname;
  const started = Date.now();
  let sock = await socksConnect(proxy.host, proxy.port, host, targetPort, proxy.user, proxy.pass, timeoutMs);
  try {
    if (u.protocol === 'https:') {
      sock = await new Promise((resolve, reject) => {
        const t = tls.connect({ socket: sock, servername: host, rejectUnauthorized: false });
        t.setTimeout(timeoutMs, () => reject(new Error('tls timeout')));
        t.once('secureConnect', () => resolve(t));
        t.once('error', reject);
      });
    }
    const reqPath = (u.pathname || '/') + (u.search || '');
    const req = `GET ${reqPath} HTTP/1.1\r\nHost: ${u.host}\r\nUser-Agent: ARAL-VPN-Desktop\r\nAccept: */*\r\nConnection: close\r\n\r\n`;
    await new Promise((resolve, reject) => {
      let buf = '';
      const timer = setTimeout(() => {
        sock.destroy();
        reject(new Error('response timeout'));
      }, timeoutMs);
      const onData = (chunk) => {
        buf += chunk.toString('latin1');
        if (buf.includes('\r\n')) {
          clearTimeout(timer);
          sock.removeListener('data', onData);
          const status = /^HTTP\/\d(?:\.\d)?\s+(\d{3})/.exec(buf);
          if (!status) return reject(new Error('bad response'));
          const code = Number(status[1]);
          if (code >= 200 && code < 500) resolve();
          else reject(new Error(`HTTP ${code}`));
        }
      };
      sock.on('data', onData);
      sock.once('error', (e) => {
        clearTimeout(timer);
        reject(e);
      });
      sock.write(req);
    });
    return Date.now() - started;
  } finally {
    try { sock.destroy(); } catch (_) { /* ignore */ }
  }
}

class XrayCore {
  constructor({ binPath, workDir, log = () => {} }) {
    this.binPath = binPath ? path.resolve(binPath) : binPath;
    this.workDir = workDir;
    this.log = log;
    this.proc = null;
    this.ports = null;
    this.configPath = path.join(workDir, 'config.json');
    this.apiAddress = null;
  }

  _spawn(config, configPath, extraEnv = {}) {
    fs.mkdirSync(path.dirname(configPath), { recursive: true });
    fs.writeFileSync(configPath, JSON.stringify(config, null, 2));
    const child = spawn(this.binPath, ['run', '-c', configPath], {
      cwd: path.dirname(configPath),
      env: { ...process.env, ...extraEnv },
      stdio: ['ignore', 'pipe', 'pipe'],
    });
    child.stdout.on('data', (d) => this.log(`[xray] ${String(d).trim()}`));
    child.stderr.on('data', (d) => this.log(`[xray] ${String(d).trim()}`));
    return child;
  }

  /** Starts the long-lived client for [profile]; resolves with the bound ports. */
  async start(profile, settings, preferredPorts = {}) {
    await this.stop();
    const socksPort = await freePort(preferredPorts.socksPort || settings.socksPort || 10808);
    const httpPort = await freePort(preferredPorts.httpPort || (socksPort + 1));
    const apiPort = await freePort(socksPort + 3);
    const config = require('./xray-config').buildRuntimeConfig(profile, settings, { socksPort, httpPort, apiPort });
    const child = this._spawn(config, this.configPath);
    this.proc = child;
    this.ports = { socksPort, httpPort, apiPort };
    this.apiAddress = `127.0.0.1:${apiPort}`;
    child.once('exit', (code, signal) => {
      if (this.proc === child) {
        this.proc = null;
        this.onExit?.(code, signal);
      }
    });

    const deadline = Date.now() + 10_000;
    while (Date.now() < deadline) {
      if (child.exitCode != null) break;
      if (await portOpen('127.0.0.1', socksPort, 200)) {
        return this.ports;
      }
      await new Promise((r) => setTimeout(r, 120));
    }
    await this.stop();
    throw new Error('Xray core did not start');
  }

  async stop() {
    const p = this.proc;
    this.proc = null;
    this.ports = null;
    this.apiAddress = null;
    if (!p) return;
    try { p.kill('SIGTERM'); } catch (_) { /* ignore */ }
    await new Promise((resolve) => {
      if (p.exitCode != null) return resolve();
      const t = setTimeout(() => {
        try { p.kill('SIGKILL'); } catch (_) { /* ignore */ }
        resolve();
      }, 1500);
      p.once('exit', () => { clearTimeout(t); resolve(); });
    });
  }

  get running() {
    return !!this.proc && this.proc.exitCode == null;
  }

  /**
   * Reads cumulative up/down bytes of the "proxy" outbound.
   * Returns { up, down } or null when the API did not answer.
   */
  async queryTraffic() {
    if (!this.running || !this.apiAddress) return null;
    if (this._queryBusy) return null;
    this._queryBusy = true;
    try {
      const out = await new Promise((resolve, reject) => {
        execFile(this.binPath, ['api', 'statsquery', `--server=${this.apiAddress}`, '-pattern', 'outbound>>>proxy>>>traffic>>>'], { timeout: 2000 }, (err, stdout) => {
          if (err) reject(err); else resolve(stdout);
        });
      });
      let json;
      try { json = JSON.parse(out); } catch (_) { return null; }
      let up = 0;
      let down = 0;
      for (const stat of json.stat || []) {
        if (stat.name === 'outbound>>>proxy>>>traffic>>>uplink') up = Number(stat.value) || 0;
        if (stat.name === 'outbound>>>proxy>>>traffic>>>downlink') down = Number(stat.value) || 0;
      }
      return { up, down };
    } catch (_) {
      return null;
    } finally {
      this._queryBusy = false;
    }
  }

  /**
   * Real-delay test through the node (3 attempts, like the Android core).
   * Returns milliseconds or -1.
   */
  async measureDelay(profile, settings, testUrl) {
    if (!isProtocolSupported(profile)) return PING_FAIL;
    const url = testUrl || 'https://www.gstatic.com/generate_204';
    const port = await freePort(0);
    const cfgPath = path.join(this.workDir, `speedtest-${port}.json`);
    let lastErr = null;
    for (let attempt = 0; attempt < 3; attempt++) {
      let child = null;
      try {
        const config = buildProxyOnlyConfig(profile, settings, port);
        child = this._spawn(config, cfgPath);
        const deadline = Date.now() + 5000;
        let up = false;
        while (Date.now() < deadline) {
          if (child.exitCode != null) break;
          if (await portOpen('127.0.0.1', port, 150)) { up = true; break; }
          await new Promise((r) => setTimeout(r, 80));
        }
        if (up) {
          const ms = await httpViaSocks({ host: '127.0.0.1', port }, url, 9000);
          try { child.kill('SIGTERM'); } catch (_) { /* ignore */ }
          child = null;
          return ms;
        }
      } catch (e) {
        lastErr = e;
      } finally {
        if (child) {
          try { child.kill('SIGTERM'); } catch (_) { /* ignore */ }
          await new Promise((r) => setTimeout(r, 120));
        }
        try { fs.unlinkSync(cfgPath); } catch (_) { /* ignore */ }
      }
      if (attempt < 2) await new Promise((r) => setTimeout(r, 200 + attempt * 350));
    }
    if (lastErr) this.log(`[xray] delay test failed (${profile.name}): ${lastErr.message}`);
    return PING_FAIL;
  }
}

module.exports = {
  XrayCore, PING_TESTING, PING_FAIL, freePort, portOpen, socksConnect, httpViaSocks,
};
