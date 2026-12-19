'use strict';

/**
 * Share-link parser and serializer, ported 1:1 from the Android app's
 * ConfigParser.kt so desktop subscriptions and manual configs behave the same:
 * vmess, vless, trojan, ss, hysteria2, tuic, juicity, socks, http.
 */

const { newId, b64Decode, b64Encode, b64UrlEncode } = require('./util');

function urlDecode(s) {
  try { return decodeURIComponent(s); } catch (_) { return s; }
}

function enc(s) {
  try { return encodeURIComponent(s); } catch (_) { return String(s); }
}

function parseHostPort(hp) {
  if (hp.startsWith('[')) {
    const end = hp.indexOf(']');
    if (end > 0) {
      const host = hp.slice(1, end);
      const rest = hp.slice(end + 1);
      const port = rest.startsWith(':') ? (parseInt(rest.slice(1), 10) || 443) : 443;
      return [host, port];
    }
  }
  const idx = hp.lastIndexOf(':');
  if (idx > 0) {
    return [hp.slice(0, idx), parseInt(hp.slice(idx + 1), 10) || 443];
  }
  return [hp, 443];
}

function splitUri(link) {
  const body = link.slice(link.indexOf('://') + 3);
  const hashAt = body.indexOf('#');
  const fragment = hashAt >= 0 ? urlDecode(body.slice(hashAt + 1)) : '';
  const mainAll = hashAt >= 0 ? body.slice(0, hashAt) : body;
  const qAt = mainAll.indexOf('?');
  const queryRaw = qAt >= 0 ? mainAll.slice(qAt + 1) : '';
  const params = {};
  if (queryRaw) {
    for (const pair of queryRaw.split('&')) {
      const eq = pair.indexOf('=');
      const k = urlDecode(eq >= 0 ? pair.slice(0, eq) : pair);
      const v = urlDecode(eq >= 0 ? pair.slice(eq + 1) : '');
      if (k) params[k.toLowerCase()] = v;
    }
  }
  const main = qAt >= 0 ? mainAll.slice(0, qAt) : mainAll;
  const slash = main.indexOf('/');
  const authority = slash >= 0 ? main.slice(0, slash) : main;
  const path = slash >= 0 ? '/' + main.slice(slash + 1) : '';
  const at = authority.lastIndexOf('@');
  const userInfo = at >= 0 ? authority.slice(0, at) : '';
  const hostPort = at >= 0 ? authority.slice(at + 1) : authority;
  const [host, port] = parseHostPort(hostPort);
  return { fragment, params, userInfo, host, port, path };
}

function parseVmess(link, source) {
  const payload = b64Decode(link.slice(link.indexOf('://') + 3));
  if (!payload) return null;
  let json;
  try { json = JSON.parse(payload); } catch (_) { return null; }
  const address = String(json.add || '');
  const port = Number(json.port) || parseInt(json.port, 10);
  if (!address || !port) return null;
  const net = String(json.net || 'tcp').toLowerCase();
  const tlsFlag = String(json.tls || '').toLowerCase();
  return {
    id: newId(),
    name: String(json.ps || '') || 'VMess',
    protocol: 'vmess',
    address,
    port,
    uuid: String(json.id || ''),
    password: '',
    security: String(json.scy || 'auto') || 'auto',
    network: net === 'h2' ? 'http' : net,
    headerType: String(json.type || ''),
    host: String(json.host || ''),
    path: String(json.path || ''),
    sni: String(json.sni || ''),
    alpn: String(json.alpn || ''),
    fingerprint: String(json.fp || ''),
    allowInsecure: false,
    serviceName: net === 'grpc' ? String(json.path || '') : '',
    flow: '',
    tls: tlsFlag === 'tls' ? 'tls' : 'none',
    pbk: '', sid: '', spiderX: '',
    alterId: Number(json.aid) || parseInt(json.aid, 10) || 0,
    source,
    groupName: '',
    rawLink: link,
  };
}

function parseVlessLike(link, protocol, source) {
  const parsed = splitUri(link);
  if (!parsed.host) return null;
  const p = parsed.params;
  const security = String(p.security || '').toLowerCase();
  let network = String(p.type || 'tcp').toLowerCase();
  if (network === 'h2') network = 'http';
  return {
    id: newId(),
    name: parsed.fragment || `${protocol}-${parsed.host}`,
    protocol,
    address: parsed.host,
    port: parsed.port,
    uuid: protocol === 'vless' ? parsed.userInfo : '',
    password: protocol === 'trojan' ? parsed.userInfo : '',
    security: p.encryption != null ? p.encryption : (protocol === 'vless' ? 'none' : ''),
    network,
    headerType: p.headertype || '',
    host: p.host || '',
    path: p.path || '',
    sni: p.sni || p.host || '',
    alpn: p.alpn || '',
    fingerprint: p.fp || '',
    allowInsecure: ['1', 'true'].includes(p.allowinsecure || p.insecure || '0'),
    serviceName: p.servicename || '',
    flow: p.flow || '',
    tls: security === 'tls' ? 'tls' : security === 'reality' ? 'reality' : 'none',
    pbk: p.pbk || '',
    sid: p.sid || '',
    spiderX: p.spx || p.spiderx || '',
    alterId: 0,
    source,
    groupName: '',
    rawLink: link,
  };
}

function decodeSsUserInfo(userInfo) {
  const decoded = b64Decode(userInfo);
  const raw = decoded && decoded.includes(':') ? decoded : userInfo;
  const idx = raw.indexOf(':');
  if (idx <= 0) return null;
  return [raw.slice(0, idx), raw.slice(idx + 1)];
}

function parseShadowsocks(link, source) {
  const body = link.slice(link.indexOf('://') + 3);
  const hashAt = body.indexOf('#');
  const fragment = hashAt >= 0 ? urlDecode(body.slice(hashAt + 1)) : 'SS';
  let main = hashAt >= 0 ? body.slice(0, hashAt) : body;
  main = main.split('?')[0];
  let creds;
  let hostPort;
  const at = main.indexOf('@');
  if (at >= 0) {
    creds = decodeSsUserInfo(main.slice(0, at));
    if (!creds) return null;
    hostPort = main.slice(at + 1).split('/')[0];
  } else {
    const decoded = b64Decode(main.split('/')[0]);
    if (!decoded) return null;
    const at2 = decoded.indexOf('@');
    if (at2 <= 0) return null;
    creds = decodeSsUserInfo(decoded.slice(0, at2));
    if (!creds) return null;
    hostPort = decoded.slice(at2 + 1);
  }
  const [host, port] = parseHostPort(hostPort);
  if (!host) return null;
  return {
    id: newId(), name: fragment, protocol: 'ss', address: host, port,
    uuid: '', password: creds[1], security: creds[0], network: 'tcp',
    headerType: '', host: '', path: '', sni: '', alpn: '', fingerprint: '',
    allowInsecure: false, serviceName: '', flow: '', tls: 'none',
    pbk: '', sid: '', spiderX: '', alterId: 0, source, groupName: '', rawLink: link,
  };
}

function parseHysteria2(link, source) {
  const parsed = splitUri(link);
  if (!parsed.host) return null;
  const p = parsed.params;
  return {
    id: newId(), name: parsed.fragment || `Hysteria2-${parsed.host}`,
    protocol: 'hysteria2', address: parsed.host, port: parsed.port,
    uuid: '', password: parsed.userInfo, security: '', network: 'udp',
    headerType: p.obfs || '', host: '', path: p['obfs-password'] || '',
    sni: p.sni || '', alpn: '', fingerprint: '',
    allowInsecure: (p.insecure || '0') === '1', serviceName: '', flow: '',
    tls: 'tls', pbk: '', sid: '', spiderX: '', alterId: 0,
    source, groupName: '', rawLink: link,
  };
}

function parseTuic(link, protocol, source) {
  const parsed = splitUri(link);
  if (!parsed.host) return null;
  const p = parsed.params;
  let uuid, pass;
  if (protocol === 'tuic') {
    const c = parsed.userInfo.indexOf(':');
    uuid = c >= 0 ? parsed.userInfo.slice(0, c) : parsed.userInfo;
    pass = c >= 0 ? parsed.userInfo.slice(c + 1) : '';
  } else {
    uuid = p.uuid || '';
    pass = parsed.userInfo;
  }
  return {
    id: newId(), name: parsed.fragment || `${protocol}-${parsed.host}`,
    protocol, address: parsed.host, port: parsed.port, uuid, password: pass,
    security: '', network: 'udp', headerType: '', host: '', path: '',
    sni: p.sni || '', alpn: p.alpn || '', fingerprint: '',
    allowInsecure: (p.allow_insecure || p.allowinsecure || p.insecure || '0') === '1',
    serviceName: '', flow: '', tls: 'tls', pbk: '', sid: '', spiderX: '',
    alterId: 0, source, groupName: '', rawLink: link,
  };
}

function parseSocksHttp(link, protocol, source) {
  const parsed = splitUri(link);
  if (!parsed.host) return null;
  const c = parsed.userInfo.indexOf(':');
  return {
    id: newId(), name: parsed.fragment || `${protocol}-${parsed.host}`,
    protocol, address: parsed.host, port: parsed.port,
    uuid: c >= 0 ? parsed.userInfo.slice(0, c) : parsed.userInfo,
    password: c >= 0 ? parsed.userInfo.slice(c + 1) : '',
    security: '', network: 'tcp', headerType: '', host: '', path: '',
    sni: '', alpn: '', fingerprint: '', allowInsecure: false, serviceName: '',
    flow: '', tls: 'none', pbk: '', sid: '', spiderX: '', alterId: 0,
    source, groupName: '', rawLink: link,
  };
}

/** Parse a single share link into a profile, or null. */
function parseShareLink(link, source = 'manual') {
  if (typeof link !== 'string') return null;
  const trimmed = link.trim();
  if (!trimmed || trimmed.startsWith('#') || trimmed.startsWith('//')) return null;
  const scheme = trimmed.includes('://') ? trimmed.slice(0, trimmed.indexOf('://')).toLowerCase() : '';
  try {
    switch (scheme) {
      case 'vmess': return parseVmess(trimmed, source);
      case 'vless': return parseVlessLike(trimmed, 'vless', source);
      case 'trojan': return parseVlessLike(trimmed, 'trojan', source);
      case 'ss': return parseShadowsocks(trimmed, source);
      case 'hysteria2':
      case 'hy2': return parseHysteria2(trimmed, source);
      case 'tuic': return parseTuic(trimmed, 'tuic', source);
      case 'juicity': return parseTuic(trimmed, 'juicity', source);
      case 'socks':
      case 'socks5':
      case 'socks4': return parseSocksHttp(trimmed, 'socks', source);
      case 'http':
      case 'https': return parseSocksHttp(trimmed, 'http', source);
      default: return null;
    }
  } catch (_) {
    return null;
  }
}

// ------------------------------------------------------------- share links

function queryOf(params) {
  return params
    .filter(([, v]) => v != null && v !== '')
    .map(([k, v]) => `${k}=${enc(v)}`)
    .join('&');
}

function buildStandardLink(p, name) {
  const scheme = String(p.protocol || '').toLowerCase();
  const user = scheme === 'vless' ? p.uuid : p.password;
  const params = [];
  params.push(['type', p.network || 'tcp']);
  params.push(['security', p.tls === 'tls' ? 'tls' : p.tls === 'reality' ? 'reality' : 'none']);
  if (p.headerType) params.push(['headerType', p.headerType]);
  if (p.host) params.push(['host', p.host]);
  if (p.path) params.push(['path', p.path]);
  if (p.serviceName) params.push(['serviceName', p.serviceName]);
  if (p.sni) params.push(['sni', p.sni]);
  if (p.alpn) params.push(['alpn', p.alpn]);
  if (p.fingerprint) params.push(['fp', p.fingerprint]);
  if (p.flow) params.push(['flow', p.flow]);
  if (p.allowInsecure) params.push(['allowInsecure', '1']);
  if (scheme === 'vless' && p.security) params.push(['encryption', p.security]);
  if (String(p.tls).toLowerCase() === 'reality') {
    if (p.pbk) params.push(['pbk', p.pbk]);
    if (p.sid) params.push(['sid', p.sid]);
    if (p.spiderX) params.push(['spx', p.spiderX]);
  }
  return `${scheme}://${enc(user)}@${p.address}:${p.port}?${queryOf(params)}#${name}`;
}

function buildVmessLink(p) {
  const json = {
    v: '2', ps: p.name, add: p.address, port: String(p.port), id: p.uuid,
    aid: String(p.alterId || 0), scy: p.security || 'auto', net: p.network || 'tcp',
    type: p.headerType || 'none', host: p.host || '', path: p.path || '',
    tls: String(p.tls).toLowerCase() === 'tls' ? 'tls' : '', sni: p.sni || '',
    alpn: p.alpn || '', fp: p.fingerprint || '',
  };
  return `vmess://${b64Encode(JSON.stringify(json))}`;
}

function buildSsLink(p, name) {
  const userInfo = b64UrlEncode(`${p.security}:${p.password}`);
  return `ss://${userInfo}@${p.address}:${p.port}#${name}`;
}

function buildHysteriaLink(p, name) {
  const params = [];
  if (p.sni) params.push(['sni', p.sni]);
  if (p.allowInsecure) params.push(['insecure', '1']);
  if (p.headerType) params.push(['obfs', p.headerType]);
  if (p.path && p.headerType) params.push(['obfs-password', p.path]);
  const q = queryOf(params);
  return `hysteria2://${enc(p.password)}@${p.address}:${p.port}${q ? `?${q}` : ''}#${name}`;
}

function buildTuicLink(p, name) {
  const params = [];
  if (p.sni) params.push(['sni', p.sni]);
  if (p.alpn) params.push(['alpn', p.alpn]);
  if (p.allowInsecure) params.push(['allow_insecure', '1']);
  const q = queryOf(params);
  const suffix = q ? `?${q}` : '';
  const scheme = String(p.protocol).toLowerCase();
  return scheme === 'tuic'
    ? `tuic://${enc(p.uuid)}:${enc(p.password)}@${p.address}:${p.port}${suffix}#${name}`
    : `juicity://${enc(p.password)}@${p.address}:${p.port}${suffix}&uuid=${enc(p.uuid)}#${name}`;
}

function buildSocksLink(p, name) {
  const scheme = String(p.protocol).toLowerCase();
  if (p.uuid) {
    return `${scheme}://${b64Encode(`${p.uuid}:${p.password}`)}@${p.address}:${p.port}#${name}`;
  }
  return `${scheme}://${p.address}:${p.port}#${name}`;
}

/** Rebuilds a v2rayNG-compatible share link from a stored profile. */
function toShareLink(p) {
  if (!p || !p.address || !(p.port >= 1 && p.port <= 65535)) return null;
  try {
    const name = enc(p.name || p.address);
    switch (String(p.protocol || '').toLowerCase()) {
      case 'vmess': return buildVmessLink(p);
      case 'vless':
      case 'trojan': return buildStandardLink(p, name);
      case 'ss': return buildSsLink(p, name);
      case 'hysteria2':
      case 'hy2': return buildHysteriaLink(p, name);
      case 'tuic':
      case 'juicity': return buildTuicLink(p, name);
      case 'socks':
      case 'http': return buildSocksLink(p, name);
      default: return p.rawLink || null;
    }
  } catch (_) {
    return p.rawLink || null;
  }
}

/** Parse the body of a subscription (plain text or base64) into profiles. */
function parseSubscriptionBody(body, groupName, source = 'sub') {
  let text = String(body || '');
  const trimmed = text.trim();
  if (!trimmed) return [];
  let decoded = text;
  if (!trimmed.includes('://') && trimmed.length > 16) {
    decoded = b64Decode(trimmed) || text;
  }
  const out = [];
  for (const rawLine of decoded.split(/\r?\n/)) {
    const line = rawLine.trim();
    if (!line) continue;
    const profile = parseShareLink(line, source);
    if (profile) {
      profile.groupName = groupName;
      out.push(profile);
    }
  }
  return out;
}

module.exports = {
  parseShareLink, toShareLink, parseSubscriptionBody, b64Decode,
};
