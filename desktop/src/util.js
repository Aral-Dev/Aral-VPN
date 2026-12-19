'use strict';

const crypto = require('crypto');

/** Generates a short random id, like the Android ConfigParser.newId(). */
function newId() {
  return crypto.randomBytes(16).toString('hex');
}

/** Tolerant base64 decoder (std/url-safe, missing padding). Returns a UTF-8 string or null. */
function b64Decode(data) {
  if (typeof data !== 'string') return null;
  const cleaned = data.trim().replace(/[\r\n ]/g, '');
  if (!cleaned) return null;
  const variants = [
    cleaned,
    cleaned.replace(/-/g, '+').replace(/_/g, '/'),
    cleaned.replace(/\+/g, '-').replace(/\//g, '_'),
  ];
  for (const variant of variants) {
    const padded = variant + '='.repeat((4 - (variant.length % 4)) % 4);
    try {
      if (!/^[A-Za-z0-9+/=_-]+$/.test(padded)) continue;
      const out = Buffer.from(padded, 'base64').toString('utf8');
      if (out && !out.includes('\uFFFD')) return out;
    } catch (_) {
      // try next variant
    }
  }
  return null;
}

function b64Encode(text) {
  return Buffer.from(String(text), 'utf8').toString('base64');
}

function b64UrlEncode(text) {
  return Buffer.from(String(text), 'utf8').toString('base64')
    .replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
}

// ---------------------------------------------------------------- formatting

/** Speed in bytes per second, e.g. "1.2 MB/s" (same as Android formatBytes). */
function formatBytes(bytesPerSec) {
  if (bytesPerSec == null || bytesPerSec < 0) return '—';
  const b = Number(bytesPerSec);
  if (b >= 1048576) return `${(b / 1048576).toFixed(1)} MB/s`;
  if (b >= 1024) return `${Math.round(b / 1024)} KB/s`;
  return `${Math.round(b)} B/s`;
}

/** Data amount in bytes, e.g. "12.4 GB" (same as Android formatSize). */
function formatSize(bytes) {
  if (!bytes || bytes <= 0) return '0 B';
  const b = Number(bytes);
  if (b >= 1024 * 1024 * 1024) return `${(b / (1024 * 1024 * 1024)).toFixed(2)} GB`;
  if (b >= 1024 * 1024) return `${(b / (1024 * 1024)).toFixed(1)} MB`;
  if (b >= 1024) return `${Math.round(b / 1024)} KB`;
  return `${Math.round(b)} B`;
}

/** Volume in bytes for people, e.g. "12.4 GB" (Android foxBytes). */
function foxBytes(bytes) {
  if (!bytes || bytes <= 0) return '0';
  const units = ['B', 'KB', 'MB', 'GB', 'TB'];
  let value = Number(bytes);
  let index = 0;
  while (value >= 1024 && index < units.length - 1) {
    value /= 1024;
    index++;
  }
  return index === 0 ? `${bytes} B` : `${value.toFixed(1)} ${units[index]}`;
}

function formatDuration(seconds) {
  const s = Math.max(0, Math.floor(seconds || 0));
  const hh = String(Math.floor(s / 3600)).padStart(2, '0');
  const mm = String(Math.floor((s % 3600) / 60)).padStart(2, '0');
  const ss = String(s % 60).padStart(2, '0');
  return `${hh}:${mm}:${ss}`;
}

function formatPing(ping) {
  return ping == null || ping < 0 ? '—' : `${ping} ms`;
}

/** ISO country code to flag emoji. */
function flagEmoji(code) {
  const c = String(code || '').trim().toUpperCase();
  if (!/^[A-Z]{2}$/.test(c)) return '';
  return String.fromCodePoint(...[...c].map((ch) => 0x1f1e6 + ch.charCodeAt(0) - 65));
}

function protocolBadge(protocol) {
  return String(protocol || '').toUpperCase();
}

/** "2026-01-31T…Z" → "2026/01/31" (Android resetDateText). */
function resetDateText(iso) {
  if (!iso) return '';
  const m = /^(\d{4})-(\d{2})-(\d{2})/.exec(String(iso));
  if (m) return `${m[1]}/${m[2]}/${m[3]}`;
  return String(iso).slice(0, 10);
}

// ------------------------------------------------------------------ day keys

/** Local calendar day key "yyyy-MM-dd" (local timezone, not UTC). */
function dayKey(date = new Date()) {
  const y = date.getFullYear();
  const m = String(date.getMonth() + 1).padStart(2, '0');
  const d = String(date.getDate()).padStart(2, '0');
  return `${y}-${m}-${d}`;
}

function parseDayKey(key) {
  const m = /^(\d{4})-(\d{2})-(\d{2})$/.exec(String(key || ''));
  if (!m) return null;
  return new Date(Number(m[1]), Number(m[2]) - 1, Number(m[3]));
}

// ---------------------------------------------------------------- JSON paths

/** Reads a nested value, e.g. path ["proxy","transport"] (Android getJsonPath). */
function getJsonPath(obj, path) {
  let cur = obj;
  for (const key of path) {
    if (cur == null || typeof cur !== 'object' || Array.isArray(cur)) return undefined;
    cur = cur[key];
  }
  return cur === null ? undefined : cur;
}

/** Writes a nested value, creating missing objects (Android setJsonPath). */
function setJsonPath(root, path, value) {
  let cur = root;
  for (let i = 0; i < path.length - 1; i++) {
    if (cur[path[i]] == null || typeof cur[path[i]] !== 'object' || Array.isArray(cur[path[i]])) {
      cur[path[i]] = {};
    }
    cur = cur[path[i]];
  }
  const key = path[path.length - 1];
  if (value === undefined || value === null) delete cur[key];
  else cur[key] = value;
}

// -------------------------------------------------------------- small helpers

function sleep(ms) {
  return new Promise((resolve) => setTimeout(resolve, ms));
}

function isDomain(host) {
  return !!host && !/^(\d{1,3}\.){3}\d{1,3}$/.test(host) && !host.includes(':') && host.includes('.');
}

/** Removes characters that are not valid in file names. */
function sanitizeFileName(name) {
  const cleaned = String(name || '').trim().replace(/[\\/:*?"<>|]/g, '_');
  return cleaned || 'subscription';
}

module.exports = {
  newId, b64Decode, b64Encode, b64UrlEncode,
  formatBytes, formatSize, foxBytes, formatDuration, formatPing,
  flagEmoji, protocolBadge, resetDateText,
  dayKey, parseDayKey,
  getJsonPath, setJsonPath, sleep, isDomain, sanitizeFileName,
};
