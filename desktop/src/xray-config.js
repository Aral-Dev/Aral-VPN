'use strict';

/**
 * Xray-core runtime config builder, ported from the Android app's
 * AralConfigManager.kt (which follows v2rayNG's CoreConfigManager).
 *
 * Desktop difference: instead of a TUN inbound, the app opens loopback SOCKS5
 * and HTTP inbounds and (optionally) points the desktop's system proxy at the
 * SOCKS inbound — the same "proxy mode" that WhiteVPN-Desktop uses.
 */

const { isDomain } = require('./util');

const TAG_PROXY = 'proxy';
const TAG_DIRECT = 'direct';
const TAG_BLOCK = 'block';
const TAG_DNS_OUT = 'dns-out';
const TAG_DNS = 'dns-module';
const TAG_API = 'api';

/** LAN ranges that stay direct when "bypass LAN" is on. */
const LAN_CIDRS = [
  '127.0.0.0/8', '10.0.0.0/8', '172.16.0.0/12', '192.168.0.0/16',
  '169.254.0.0/16', '100.64.0.0/10', '::1/128', 'fc00::/7', 'fe80::/10',
];

const SUPPORTED = new Set(['vless', 'vmess', 'trojan', 'ss', 'socks', 'http', 'fox']);

function isProtocolSupported(profile) {
  return !!profile && SUPPORTED.has(String(profile.protocol || '').toLowerCase());
}

function sniffing() {
  return { enabled: true, destOverride: ['http', 'tls', 'quic'], routeOnly: false };
}

function proxyOutbound(profile) {
  const protocol = String(profile.protocol || '').toLowerCase();
  const outbound = { tag: TAG_PROXY, mux: { enabled: false } };
  const settings = {};
  const stream = { network: profile.network || 'tcp' };

  switch (protocol) {
    case 'vmess':
      outbound.protocol = 'vmess';
      Object.assign(settings, {
        address: profile.address, port: profile.port, id: profile.uuid,
        security: profile.security || 'auto',
      });
      break;
    case 'vless':
      outbound.protocol = 'vless';
      Object.assign(settings, {
        address: profile.address, port: profile.port, id: profile.uuid,
        encryption: profile.security || 'none',
      });
      if (profile.flow) settings.flow = profile.flow;
      break;
    case 'trojan':
      outbound.protocol = 'trojan';
      Object.assign(settings, {
        address: profile.address, port: profile.port, password: profile.password,
      });
      if (profile.flow) settings.flow = profile.flow;
      break;
    case 'ss':
      outbound.protocol = 'shadowsocks';
      Object.assign(settings, {
        address: profile.address, port: profile.port, password: profile.password,
        method: profile.security,
      });
      break;
    case 'socks':
      outbound.protocol = 'socks';
      Object.assign(settings, { address: profile.address, port: profile.port });
      if (profile.uuid) Object.assign(settings, { user: profile.uuid, pass: profile.password });
      break;
    case 'http':
      outbound.protocol = 'http';
      Object.assign(settings, { address: profile.address, port: profile.port });
      if (profile.uuid) Object.assign(settings, { user: profile.uuid, pass: profile.password });
      break;
    case 'fox': {
      // The bundled Firefox VPN core's local SOCKS5 proxy.
      outbound.protocol = 'socks';
      const server = { address: profile.address, port: profile.port };
      if (profile.uuid) server.users = [{ user: profile.uuid, pass: profile.password }];
      settings.servers = [server];
      break;
    }
    default:
      outbound.protocol = 'freedom';
      break;
  }
  outbound.settings = settings;

  if (outbound.protocol !== 'freedom' && outbound.protocol !== 'socks' && outbound.protocol !== 'http') {
    populateTransport(stream, profile);
    populateTls(stream, profile);
    outbound.streamSettings = stream;
  }
  return outbound;
}

/** Port of v2rayNG populateTransportSettings. */
function populateTransport(stream, p) {
  const host = p.host || '';
  const path = p.path || '';
  const network = stream.network || 'tcp';
  switch (network) {
    case 'tcp': {
      const tcp = {};
      if (p.headerType === 'http') {
        const headers = {};
        if (host) {
          headers.Host = host.split(',').map((s) => s.trim()).filter(Boolean);
        }
        headers['User-Agent'] = ['Mozilla/5.0 (X11; Linux x86_64; rv:145.0) Gecko/20100101 Firefox/145.0'];
        headers['Accept-Encoding'] = ['gzip, deflate'];
        headers.Connection = ['keep-alive'];
        headers.Pragma = ['no-cache'];
        const paths = path.split(',').map((s) => s.trim()).filter(Boolean);
        tcp.header = {
          type: 'http',
          request: {
            version: '1.1', method: 'GET',
            path: paths.length ? paths : ['/'],
            headers,
          },
        };
      } else {
        tcp.header = { type: 'none' };
      }
      stream.tcpSettings = tcp;
      break;
    }
    case 'ws': {
      const ws = { path: path || '/' };
      if (host) ws.host = host;
      stream.wsSettings = ws;
      break;
    }
    case 'httpupgrade': {
      const hu = { path: path || '/' };
      if (host) hu.host = host;
      stream.httpupgradeSettings = hu;
      break;
    }
    case 'xhttp': {
      const xh = { path: path || '/' };
      if (host) xh.host = host;
      stream.xhttpSettings = xh;
      break;
    }
    case 'h2':
    case 'http': {
      stream.network = 'h2';
      stream.httpSettings = {
        host: host.split(',').map((s) => s.trim()).filter(Boolean),
        path: path || '/',
      };
      break;
    }
    case 'grpc': {
      const grpc = {
        serviceName: p.serviceName || path,
        multiMode: p.headerType === 'multi',
        idle_timeout: 60,
        health_check_timeout: 20,
      };
      if (host) grpc.authority = host;
      stream.grpcSettings = grpc;
      break;
    }
    default:
      break;
  }
}

/** Port of v2rayNG populateTlsSettings (TLS + REALITY). */
function populateTls(stream, p) {
  const security = String(p.tls || '').toLowerCase();
  if (security !== 'tls' && security !== 'reality') return;
  stream.security = security;

  let sni = '';
  if (p.sni) sni = p.sni;
  else if (p.host && isDomain(p.host.split(',')[0].trim())) sni = p.host.split(',')[0].trim();
  else if (isDomain(p.address)) sni = p.address;
  else sni = (p.host || '').split(',')[0].trim();

  const tls = {};
  if (p.allowInsecure) tls.allowInsecure = true;
  if (sni) tls.serverName = sni;
  if (p.fingerprint) tls.fingerprint = p.fingerprint;
  if (p.alpn) tls.alpn = p.alpn.split(',').map((s) => s.trim()).filter(Boolean);
  if (security === 'reality') {
    if (p.pbk) tls.publicKey = p.pbk;
    if (p.sid) tls.shortId = p.sid;
    tls.spiderX = p.spiderX || '/';
    if (!p.fingerprint) tls.fingerprint = 'chrome';
    stream.realitySettings = tls;
  } else {
    stream.tlsSettings = tls;
  }
}

/** Direct/test config: loopback SOCKS5 in, one proxy outbound. */
function buildProxyOnlyConfig(profile, settings, socksPort) {
  return {
    log: { loglevel: 'warning' },
    inbounds: [{
      tag: 'socks-in', listen: '127.0.0.1', port: socksPort, protocol: 'socks',
      settings: { auth: 'noauth', udp: true }, sniffing: sniffing(),
    }],
    outbounds: [
      proxyOutbound(profile),
      { tag: TAG_DIRECT, protocol: 'freedom' },
      { tag: TAG_BLOCK, protocol: 'blackhole' },
    ],
    routing: {
      domainStrategy: 'AsIs',
      rules: [{ type: 'field', inboundTag: ['socks-in'], outboundTag: TAG_PROXY }],
    },
  };
}

/**
 * Full desktop runtime config: SOCKS + HTTP loopback inbounds, stats API and
 * routing. DNS goes through the proxy (DoH when the outbound is Fox, because
 * Mozilla's proxy only carries a few ports).
 */
function buildRuntimeConfig(profile, settings, ports) {
  const isFox = String(profile.protocol || '').toLowerCase() === 'fox';
  const domainStrategy = settings.bypassLan ? 'IPIfNonMatch' : 'AsIs';

  const rules = [
    { type: 'field', inboundTag: [TAG_API], outboundTag: TAG_API },
    { type: 'field', inboundTag: [TAG_DNS], outboundTag: TAG_PROXY },
  ];
  if (settings.bypassLan) {
    rules.push({ type: 'field', ip: LAN_CIDRS, outboundTag: TAG_DIRECT });
  }
  rules.push({ type: 'field', inboundTag: ['socks-in', 'http-in'], outboundTag: TAG_PROXY });

  const dnsServers = isFox
    ? ['https://1.1.1.1/dns-query', 'https://8.8.8.8/dns-query']
    : [settings.remoteDns || '1.1.1.1'];

  return {
    log: { loglevel: 'warning' },
    stats: {},
    api: { tag: TAG_API, services: ['StatsService'] },
    policy: {
      system: { statsOutboundUplink: true, statsOutboundDownlink: true },
    },
    inbounds: [
      {
        tag: 'socks-in', listen: '127.0.0.1', port: ports.socksPort, protocol: 'socks',
        settings: { auth: 'noauth', udp: true }, sniffing: sniffing(),
      },
      {
        tag: 'http-in', listen: '127.0.0.1', port: ports.httpPort, protocol: 'http',
        settings: { allowTransparent: false }, sniffing: sniffing(),
      },
      {
        tag: TAG_API, listen: '127.0.0.1', port: ports.apiPort, protocol: 'dokodemo-door',
        settings: { address: '127.0.0.1' },
      },
    ],
    outbounds: [
      proxyOutbound(profile),
      {
        tag: TAG_DIRECT, protocol: 'freedom',
        settings: { domainStrategy: 'UseIP' },
      },
      { tag: TAG_BLOCK, protocol: 'blackhole' },
      { tag: TAG_DNS_OUT, protocol: 'dns' },
    ],
    dns: { tag: TAG_DNS, servers: dnsServers },
    routing: { domainStrategy, rules },
  };
}

module.exports = {
  isProtocolSupported, buildRuntimeConfig, buildProxyOnlyConfig,
  LAN_CIDRS, TAG_PROXY,
};
