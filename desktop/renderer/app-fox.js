'use strict';

/* ==========================================================================
   ARAL VPN Desktop — renderer FOX screens, FOX dialogs, Firefox sign-in
   Depends on helpers defined in app.js (loaded before this file).
   ========================================================================== */

function faNum(n) {
  try { return Number(n).toLocaleString('fa-IR'); } catch (_) { return String(n); }
}

function foxAccounts() {
  return (state && state.fox && state.fox.accounts) || [];
}

function foxActiveAccount() {
  const list = foxAccounts();
  return list.find((a) => a.active) || list[0] || null;
}

function shortServer(server) {
  return String(server || '').replace(/:443$/, '');
}

/* ------------------------------------------------------------------ banners */

function foxBannerHtml() {
  const fox = state.fox;
  if (fox.starting) {
    return `<div class="fox-banner"><span class="spinner sm"></span><span class="grow">در حال آماده‌سازی FOX…</span></div>`;
  }
  if (fox.error != null || !fox.running) {
    return `<div class="fox-banner error">${ic('warning', 's18')}<span class="grow">FOX شروع نشد. برای تلاش دوباره بزنید.</span><button type="button" class="btn btn-tonal btn-sm" data-act="foxRetryStart">تلاش دوباره</button></div>`;
  }
  return '';
}

/* --------------------------------------------------------------- FOX home */

function foxUsageHomeHtml(acc) {
  if (!acc || !acc.usage) return '';
  const u = acc.usage;
  if (u.unlimited) {
    return `<div class="usage-block" style="margin-top:10px"><div class="progress"><i style="width:100%"></i></div><div class="usage-meta"><span>حجم نامحدود</span></div></div>`;
  }
  if (u.limitBytes > 0) {
    const pct = Math.max(0, Math.min(100, Number(u.usedPercent) || 0));
    const cls = pct >= 90 ? 'red' : pct >= 70 ? 'yellow' : 'green';
    return `<div class="usage-block" style="margin-top:10px">
      <div class="progress"><i class="${cls}" style="width:${pct.toFixed(1)}%"></i></div>
      <div class="usage-meta"><span>مصرف ${foxBytes(u.usedBytes)}</span><span>باقیمانده ${foxBytes(u.remainingBytes)}</span></div>
    </div>`;
  }
  return '';
}

function renderFoxHome() {
  const fox = state.fox;
  const acc = foxActiveAccount();
  const conn = state.connState;
  const viaFox = conn === 'CONNECTED' && state.selectedProfile && state.selectedProfile.id === 'fox';
  const caption = viaFox ? 'متصل از طریق FOX' : conn === 'CONNECTED' ? 'اتصال ARAL فعال است' : 'متصل نیست';
  const locValue = fox.selectedCountry ? (fox.locationName || fox.selectedCountry) : 'پیشنهادی';
  let accountHtml;
  if (!acc) {
    accountHtml = `<div class="card fox-account-card" style="cursor:default">
      <div class="row">
        <div class="avatar-circle">${ic('person', 's18')}</div>
        <div class="grow"><div class="account-email">حساب فایرفاکس</div><div class="account-status">برای استفاده، با حساب فایرفاکس وارد شوید</div></div>
      </div>
      <button type="button" class="btn btn-primary btn-block mt-12" data-act="openLogin">${ic('person', 's18')}ورود با حساب فایرفاکس</button>
    </div>`;
  } else {
    accountHtml = `<div class="card fox-account-card" data-act="foxGoAccounts" role="button" tabindex="0">
      <div class="row">
        <div class="avatar-circle">${ic('person', 's18')}</div>
        <div class="grow"><div class="account-email">${esc(acc.email)}</div><div class="account-status ${acc.active ? 'active' : ''}">${acc.active ? 'فعال' : esc(acc.reason || acc.status || 'غیرفعال')}</div></div>
        ${ic('chevron_right', 's18')}
      </div>
      ${foxUsageHomeHtml(acc)}
    </div>`;
  }
  return `<div class="fade-in">
    ${foxBannerHtml()}
    <div class="home-grid">
      <section class="hero-card fox-hero ${conn === 'CONNECTED' ? 'connected' : ''}">
        ${connectButtonHtml(conn)}
        <div class="connect-caption">${esc(caption)}</div>
        <div class="traffic-card depth">
          <div class="metric"><div class="metric-label">${ic('arrow_downward', 's14')} دانلود</div><div class="metric-value" data-tick="down">${fmtSpeed(state.downSpeed)}</div></div>
          <div class="metric-divider"></div>
          <div class="metric"><div class="metric-label">${ic('arrow_upward', 's14')} آپلود</div><div class="metric-value" data-tick="up">${fmtSpeed(state.upSpeed)}</div></div>
          <div class="metric-divider"></div>
          <div class="metric"><div class="metric-label">${ic('schedule', 's14')} مدت</div><div class="metric-value" data-tick="timer">${fmtDur(state.timerSeconds)}</div></div>
        </div>
      </section>
      <section class="fox-home-list">
        ${accountHtml}
        <button type="button" class="card fox-location-card" data-act="foxGoServers">
          <div class="avatar-circle">${ic('public', 's18')}</div>
          <div class="grow">
            <div class="account-status">لوکیشن فعلی</div>
            <div class="account-email">${esc(locValue)}</div>
          </div>
          <span class="change">تغییر${ic('chevron_right', 's16')}</span>
        </button>
        <div class="hint" style="padding:2px 6px">
          ${fox.locations && fox.locations.length ? `سرورهای Fox — ${faNum(fox.locations.length)} لوکیشن` : 'هنوز لوکیشنی نیست. اول با حساب فایرفاکس وارد شوید.'}
        </div>
      </section>
    </div>
  </div>`;
}

/* ------------------------------------------------------------ FOX servers */

function sortedFoxLocations(locations, mode) {
  const list = [...(locations || [])];
  if (mode === 1) {
    return list.sort((a, b) => (Number(!!b.recommended) - Number(!!a.recommended)) || String(a.name || '').localeCompare(String(b.name || ''), 'fa'));
  }
  if (mode === 2) {
    return list.sort((a, b) => (Number(!!b.recommended) - Number(!!a.recommended)) || String(a.name || '').localeCompare(String(b.name || ''), 'fa'));
  }
  const rank = (l) => (l.pingMs > 0 ? 0 : (l.pingError ? 2 : 1));
  return list.sort((a, b) => (rank(a) - rank(b)) || ((a.pingMs || 0) - (b.pingMs || 0)) || (Number(!!b.recommended) - Number(!!a.recommended)) || String(a.name || '').localeCompare(String(b.name || ''), 'fa'));
}

function renderFoxServers() {
  const fox = state.fox;
  const q = (ui.foxQuery || '').trim().toLowerCase();
  const filtered = (fox.locations || []).filter((l) => {
    if (!q) return true;
    return String(l.name || '').toLowerCase().includes(q) || String(l.city || '').toLowerCase().includes(q) || String(l.code || '').toLowerCase().includes(q);
  });
  const shown = sortedFoxLocations(filtered, ui.foxSortMode);
  const sortMenu = 'foxSort';
  const sortItems = [
    [0, 'کمترین پینگ', 'speed'],
    [1, 'نام (الفبا)', 'sort'],
    [2, 'پیشنهادی', 'star'],
  ];
  let listHtml;
  if (!shown.length) {
    listHtml = `<div class="empty-state">${ic('public', 's38')}<div>${fox.locations && fox.locations.length ? 'کشوری پیدا نشد.' : 'هنوز لوکیشنی نیست. اول با حساب فایرفاکس وارد شوید.'}</div></div>`;
  } else {
    listHtml = `<div class="loc-list">${shown.map((l) => {
      const selected = l.recommended ? !fox.selectedCountry : (fox.selectedCountry || '').toLowerCase() === String(l.code || '').toLowerCase();
      const hasPing = l.pingMs > 0;
      const subParts = [l.city, l.code, shortServer(l.server)].filter(Boolean).map((x) => String(x));
      return `<button type="button" class="loc-card ${selected ? 'selected' : ''}" data-act="foxSelectLocation" data-code="${esc(l.code || '')}" data-recommended="${l.recommended ? '1' : ''}">
        <div class="loc-flag">${l.recommended ? '⭐' : (flagEmoji(l.code) || ic('public', 's18'))}</div>
        <div class="loc-copy">
          <div class="loc-name">${esc(l.recommended ? 'پیشنهادی' : l.name)}</div>
          <div class="loc-sub">${esc(subParts.join(' • '))}</div>
        </div>
        <span class="ping-chip ${hasPing ? pingChipClass(l.pingMs) : ''}" style="${hasPing ? '' : 'color:var(--faint)'}">${hasPing ? `${faNum(l.pingMs)} ms` : '—'}</span>
        ${selected ? `<span class="loc-check">${ic('check_circle', 's20')}</span>` : ''}
      </button>`;
    }).join('')}</div>`;
  }
  return `<div class="fade-in">
    ${foxBannerHtml()}
    <div class="toolbar">
      <div class="search-field">
        ${ic('search', 's18')}
        <input id="foxSearch" data-model="foxQuery" placeholder="جستجوی کشور یا شهر…" value="${esc(ui.foxQuery || '')}" autocomplete="off">
        ${ui.foxQuery ? `<button type="button" class="search-clear" data-act="clearFoxQuery" title="پاک کردن">${ic('close', 's16')}</button>` : ''}
      </div>
      <div class="menu-wrap" data-menu-root>
        <button type="button" class="btn btn-tonal btn-icon" data-act="openMenu" data-menu="${sortMenu}" title="مرتب‌سازی">${ic('swap_vert', 's20')}</button>
        ${ui.menu === sortMenu ? `<div class="menu">
          ${sortItems.map(([mode, label, icon]) => `<button type="button" class="menu-item ${ui.foxSortMode === mode ? 'selected' : ''}" data-act="foxSetSort" data-mode="${mode}">${ic(icon, 's18')}${label}${ui.foxSortMode === mode ? `<span class="menu-check">${ic('check', 's16')}</span>` : ''}</button>`).join('')}
        </div>` : ''}
      </div>
      <button type="button" class="btn btn-primary btn-icon" data-act="foxPingAll" title="تست پینگ لوکیشن‌ها" ${fox.pinging ? 'disabled' : ''}>${fox.pinging ? '<span class="spinner sm"></span>' : ic('network_check', 's20')}</button>
    </div>
    <div class="toolbar-info mb-8"><div class="s ${fox.pinging ? 'accent' : ''}">${fox.pinging ? 'در حال تست…' : `${faNum(shown.length)} لوکیشن`}</div></div>
    ${listHtml}
  </div>`;
}

/* ----------------------------------------------------------- FOX accounts */

function foxUsageBlockHtml(acc) {
  const u = acc.usage;
  if (!u) {
    return `<div class="usage-block"><div class="hint">حجم این حساب هنوز از فایرفاکس خوانده نشده است. «به‌روزرسانی» را بزنید.</div></div>`;
  }
  if (u.unlimited) {
    const reset = u.resetAt ? `<span>بازنشانی: ${esc(resetDate(u.resetAt))}</span>` : '';
    return `<div class="usage-block">
      <div class="progress"><i style="width:100%"></i></div>
      <div class="usage-meta"><span>حجم نامحدود</span>${reset}</div>
    </div>`;
  }
  if ((Number(u.limitBytes) || 0) > 0) {
    const pct = Math.max(0, Math.min(100, Number(u.usedPercent) || 0));
    const cls = pct >= 90 ? 'red' : pct >= 70 ? 'yellow' : 'green';
    return `<div class="usage-block">
      <div class="progress"><i class="${cls}" style="width:${pct.toFixed(1)}%"></i></div>
      <div class="usage-cols">
        <div><div class="lbl">مصرف این ماه</div><div class="val">${foxBytes(u.usedBytes)}</div></div>
        <div><div class="lbl">باقیمانده</div><div class="val">${foxBytes(u.remainingBytes)}</div></div>
      </div>
      <div class="usage-meta">
        <span>از ${foxBytes(u.limitBytes)} • ${faNum(Math.round(pct))}٪</span>
        ${u.resetAt ? `<span>بازنشانی: ${esc(resetDate(u.resetAt))}</span>` : ''}
      </div>
    </div>`;
  }
  return `<div class="usage-block"><div class="hint">حجم این حساب هنوز از فایرفاکس خوانده نشده است. «به‌روزرسانی» را بزنید.</div></div>`;
}

function renderFoxAccounts() {
  const accounts = foxAccounts();
  let body;
  if (!accounts.length) {
    body = `<div class="empty-state">
      ${ic('person', 's38')}
      <div>هنوز حساب فایرفاکسی اضافه نشده است.</div>
      <button type="button" class="btn btn-primary" data-act="openLogin">${ic('add', 's18')}افزودن حساب فایرفاکس</button>
    </div>`;
  } else {
    body = accounts.map((acc) => `<div class="card account-card">
      <div class="account-top">
        <div class="avatar-circle">${ic('person', 's18')}</div>
        <div class="grow">
          <div class="account-email">${esc(acc.email)}</div>
          <div class="account-status ${acc.active ? 'active' : ''}">${acc.active ? 'فعال' : esc(acc.reason || acc.status || '-')}</div>
        </div>
        <button type="button" class="switch ${acc.enabled ? 'on' : ''}" role="switch" aria-checked="${!!acc.enabled}" data-act="foxToggleAccount" data-id="${esc(acc.id)}" title="${acc.enabled ? 'غیرفعال کردن' : 'فعال کردن'}"><span class="knob"></span></button>
        <button type="button" class="icon-btn danger" data-act="foxAskDeleteAccount" data-id="${esc(acc.id)}" title="حذف حساب">${ic('delete', 's18')}</button>
      </div>
      ${foxUsageBlockHtml(acc)}
      <div class="account-actions">
        ${!acc.active ? `<button type="button" class="btn btn-tonal" data-act="foxActivate" data-id="${esc(acc.id)}">${ic('check_circle', 's16')}استفاده</button>` : ''}
        <button type="button" class="btn btn-tonal" data-act="foxRefreshAccount" data-id="${esc(acc.id)}">${ic('refresh', 's16')}به‌روزرسانی</button>
        ${acc.hasPassword ? `<button type="button" class="btn btn-outline" data-act="foxSignInAgain" data-id="${esc(acc.id)}">${ic('vpn_key', 's16')}ورود دوباره</button>` : ''}
      </div>
    </div>`).join('');
  }
  return `<div class="fade-in">
    ${foxBannerHtml()}
    <div class="fox-accounts-head">
      <h2>حساب‌ها</h2>
      <button type="button" class="btn btn-primary btn-sm" data-act="openLogin">${ic('add', 's18')}افزودن</button>
    </div>
    ${body}
  </div>`;
}

/* ----------------------------------------------------------- FOX settings */

function detectDnsPreset(servers) {
  const list = (servers || []).map((s) => String(s).trim()).filter(Boolean);
  for (const key of Object.keys(FOX_DNS_PRESETS)) {
    const p = FOX_DNS_PRESETS[key];
    if (p.length === list.length && p.every((x, i) => x === list[i])) return key;
  }
  return list.length === 0 ? 'system' : 'custom';
}

function syncFoxConfigModels(cfg) {
  const mtu = Number(getPath(cfg, ['tun', 'mtu'])) || 0;
  ui.mtuText = mtu > 0 ? String(mtu) : '';
  const servers = listAt(cfg, ['dns', 'servers']);
  ui.dnsText = servers.join('\n');
  ui.dnsPreset = detectDnsPreset(servers);
  ui.customDns = ui.dnsPreset === 'custom';
}

const FOX_DNS_LABELS = {
  system: 'پیش‌فرض سیستم',
  auto: 'خودکار',
  cloudflare: 'Cloudflare',
  google: 'Google',
  quad9: 'Quad9',
  cloudflare_dot: 'Cloudflare DoT',
  custom: 'سفارشی',
};

const FOX_TRANSPORTS = { h2: 'HTTP/2 (h2)', h1: 'HTTP/1.1 (h1)', h3: 'HTTP/3 (h3)' };
const FOX_IP_MODES = { auto: 'خودکار', dual: 'دوگانه', ipv6_first: 'اول IPv6', ipv4: 'فقط IPv4', ipv6: 'فقط IPv6' };

function foxChoiceMenuHtml(key, field, value, current, labels) {
  if (ui.menu !== key) return '';
  return `<div class="menu" style="width:100%">
    ${Object.keys(labels).map((k) => `<button type="button" class="menu-item ${k === current ? 'selected' : ''}" data-act="foxPickChoice" data-field="${field}" data-value="${k}">${esc(labels[k])}${k === current ? `<span class="menu-check">${ic('check', 's16')}</span>` : ''}</button>`).join('')}
  </div>`;
}

function foxChoiceRowHtml({ field, label, valueLabel, labels, current }) {
  const key = `fox-choice:${field}`;
  return `<div class="menu-wrap" data-menu-root style="width:100%">
    <button type="button" class="fox-choice-row" data-act="openMenu" data-menu="${key}">
      <span class="lbl">${esc(label)}</span><span class="val">${esc(valueLabel)}</span>${ic('expand_more', 's18')}
    </button>
    ${foxChoiceMenuHtml(key, field, label, current, labels)}
  </div>`;
}

function foxSwitchRowHtml({ field, title, sub, on, disabled }) {
  return `<div class="fox-row">
    <div class="switch-row ${disabled ? 'disabled' : ''}">
      <div class="switch-copy"><div class="t">${esc(title)}</div>${sub ? `<div class="s">${esc(sub)}</div>` : ''}</div>
      <button type="button" class="switch ${on ? 'on' : ''}" role="switch" aria-checked="${!!on}" data-act="foxSwitch" data-field="${field}" ${disabled ? 'disabled' : ''}><span class="knob"></span></button>
    </div>
  </div>`;
}

function renderFoxSettings() {
  const fox = state.fox;
  let html = foxBannerHtml();
  if (!fox.running && !fox.starting) {
    html += `<div class="card pad center"><div class="hint">تنظیمات FOX وقتی هستهٔ آن در حال اجرا باشد در دسترس است.</div></div>`;
    return `<div class="fade-in">${html}</div>`;
  }
  if (ui.foxConfig === null && !ui.foxConfigLoaded) {
    html += `<div class="card pad"><div class="working-row"><span class="spinner"></span><span>در حال خواندن تنظیمات FOX…</span></div></div>`;
    return `<div class="fade-in">${html}</div>`;
  }
  if (ui.foxConfig === null) {
    html += `<div class="card pad"><div class="hint">خواندن تنظیمات FOX ممکن نشد.</div><button type="button" class="btn btn-tonal btn-sm mt-8" data-act="foxReloadConfig">تلاش دوباره</button></div>`;
    return `<div class="fade-in">${html}</div>`;
  }
  const cfg = ui.foxConfig;
  const transport = strAt(cfg, ['proxy', 'transport'], 'h2');
  const ipMode = strAt(cfg, ['proxy', 'ip_version'], 'auto');
  const dnsPreset = ui.dnsPreset || 'system';
  const dnsFallback = boolAt(cfg, ['dns', 'fallback_to_system'], true);
  const routingOn = boolAt(cfg, ['routing', 'enabled'], true);
  const blockRules = listAt(cfg, ['routing', 'block']);
  const blockAds = blockRules.some((r) => String(r).toLowerCase() === FOX_ADS_RULE);
  const resolveDomains = boolAt(cfg, ['routing', 'resolve_domains'], false);
  const dark = state.settings.darkTheme;
  const loc = fox.locationName || '';

  html += `<div class="settings-grid">
    <div class="settings-col">
      <div class="section-title">اتصال</div>
      <div class="card fox-setting-card">
        ${foxChoiceRowHtml({ field: 'transport', label: 'انتقال (Transport)', valueLabel: FOX_TRANSPORTS[transport] || transport || 'HTTP/2 (h2)', labels: FOX_TRANSPORTS, current: transport })}
        <div class="fox-divider"></div>
        ${foxChoiceRowHtml({ field: 'ip', label: 'نسخهٔ IP', valueLabel: FOX_IP_MODES[ipMode] || ipMode || 'خودکار', labels: FOX_IP_MODES, current: ipMode })}
        <div class="fox-divider"></div>
        <div class="fox-inline-save">
          <div class="field"><label for="foxMtu">MTU</label><input class="input mono" id="foxMtu" data-model="foxMtu" inputmode="numeric" maxlength="4" value="${esc(ui.mtuText || '')}" placeholder="پیش‌فرض"></div>
          <button type="button" class="btn btn-tonal" data-act="foxSaveMtu">ذخیره</button>
        </div>
        <div class="fox-hint">بین ۱۲۸۰ تا ۹۰۰۰؛ خالی یعنی پیش‌فرض</div>
      </div>

      <div class="section-title">DNS</div>
      <div class="card fox-setting-card">
        ${foxChoiceRowHtml({ field: 'dns', label: 'سرورهای DNS', valueLabel: FOX_DNS_LABELS[dnsPreset] || 'سفارشی', labels: FOX_DNS_LABELS, current: dnsPreset })}
        ${ui.customDns ? `<div class="fox-custom-dns">
          <textarea class="textarea mono ltr" id="foxDns" data-model="foxDns" rows="4" placeholder="https://1.1.1.1/dns-query">${esc(ui.dnsText || '')}</textarea>
          <div class="fox-hint" style="padding:0">هر خط یا کاما یک سرور DNS؛ مثلاً 1.1.1.1 یا https://1.1.1.1/dns-query</div>
          <button type="button" class="btn btn-primary btn-sm" data-act="foxSaveDns">ذخیره</button>
        </div>` : ''}
        <div class="fox-divider"></div>
        ${foxSwitchRowHtml({ field: 'dnsFallback', title: 'بازگشت به DNS سیستم', sub: 'اگر سرورهای بالا پاسخ ندادند از DNS سیستم استفاده شود.', on: dnsFallback })}
      </div>

      <div class="section-title">مسیریابی</div>
      <div class="card fox-setting-card">
        ${foxSwitchRowHtml({ field: 'routingOn', title: 'مسیریابی هوشمند', sub: 'ترافیک بر اساس قوانین مسیریابی FOX هدایت شود.', on: routingOn })}
        <div class="fox-divider"></div>
        ${foxSwitchRowHtml({ field: 'blockAds', title: 'مسدودسازی تبلیغات', sub: 'دامنه‌های تبلیغاتی و ردیاب (geosite:category-ads-all) مسدود شوند.', on: blockAds, disabled: !routingOn })}
        <div class="fox-divider"></div>
        ${foxSwitchRowHtml({ field: 'resolveDomains', title: 'تشخیص دامنه‌ها', sub: 'دامنه‌های مقصد پیش از اعمال قوانین مسیریابی resolve شوند.', on: resolveDomains, disabled: !routingOn })}
      </div>
    </div>
    <div class="settings-col">
      <div class="section-title">ظاهر</div>
      <div class="card fox-setting-card">
        ${foxSwitchRowHtml({ field: 'darkTheme', title: 'حالت تاریک', sub: 'تم روشن یا تاریک کل برنامه (مشترک با ARAL).', on: dark })}
      </div>

      <div class="section-title">تنظیمات</div>
      <div class="card fox-setting-card">
        <button type="button" class="fox-click-row" data-act="openFoxLogs"><span>گزارش‌ها</span><span class="row">${ic('terminal', 's18')}${ic('chevron_right', 's18')}</span></button>
        <div class="fox-divider"></div>
        <button type="button" class="fox-click-row" data-act="foxResetAll" style="color:var(--error)"><span>بازنشانی تنظیمات FOX</span><span class="row">${ic('refresh', 's18')}</span></button>
      </div>

      <div class="section-title">درباره</div>
      <div class="card fox-settings-about">
        <div class="v">نسخهٔ ${esc(state.version)} دسکتاپ</div>
        <div class="a">FOX هستهٔ متن‌باز Arman VPN (پروانهٔ GPL-3.0) را داخل ARAL اجرا می‌کند.</div>
        ${fox.running && loc ? `<div class="r">پیشنهادی: ${esc(loc)}</div>` : ''}
      </div>
    </div>
  </div>`;
  return `<div class="fade-in">${html}</div>`;
}

function foxSubtitle() {
  switch (ui.foxTab) {
    case 0: return 'وی‌پی‌ان فایرفاکس — اپ دوم داخل ARAL';
    case 1: return 'لوکیشن‌ها و سرورهای FOX';
    case 2: return 'حساب‌های فایرفاکس و حجم باقی‌مانده';
    default: return 'تنظیمات هستهٔ FOX';
  }
}

function renderFoxScreen() {
  const titles = ['خانه', 'سرورها', 'حساب‌ها', 'تنظیمات'];
  let content;
  if (ui.foxTab === 0) content = renderFoxHome();
  else if (ui.foxTab === 1) content = renderFoxServers();
  else if (ui.foxTab === 2) content = renderFoxAccounts();
  else content = renderFoxSettings();
  return `${topbarHtml(titles[ui.foxTab] || 'FOX', foxSubtitle())}
    <div class="content"><div class="content-inner">${content}</div></div>`;
}

/* --------------------------------------------------------------- FOX modals */

function renderFoxModal() {
  const m = ui.modal;
  if (!m) return '';
  if (m.type === 'deleteAccount') {
    return `<div class="overlay" data-act="overlayClick"><div class="modal">
      ${modalHead('delete', 'حذف حساب', m.email)}
      <p class="modal-text">حساب ${esc(m.email)} حذف شود؟</p>
      <div class="modal-actions"><button type="button" class="btn btn-ghost" data-act="closeModal">انصراف</button><button type="button" class="btn btn-danger" data-act="foxDeleteAccountConfirm" data-id="${esc(m.id)}">حذف حساب</button></div>
    </div></div>`;
  }
  if (m.type === 'foxLogs') {
    let body;
    if (m.entries === null || m.entries === undefined) {
      body = `<div class="empty-state" style="padding:28px"><span class="spinner"></span></div>`;
    } else if (!m.entries.length) {
      body = `<div class="log-box">گزارشی نیست.</div>`;
    } else {
      body = `<div class="log-box">${m.entries.map((e) => {
        const lvl = String(e.level || '').toLowerCase();
        const isErr = lvl === 'error' || lvl === 'err' || lvl === 'fatal';
        const line = `${e.level ? `[${e.level}] ` : ''}${e.message || ''}`;
        return `<div class="${isErr ? 'err' : ''}">${esc(line)}</div>`;
      }).join('')}</div>`;
    }
    return `<div class="overlay" data-act="overlayClick"><div class="modal wide">
      ${modalHead('terminal', 'گزارش‌های FOX', 'آخرین رویدادهای هستهٔ FOX')}
      ${body}
      <div class="modal-actions"><button type="button" class="btn btn-ghost" data-act="closeModal">بستن</button></div>
    </div></div>`;
  }
  return '';
}

/* ---------------------------------------------------------- Firefox sign-in */

const LOGIN_PROBLEMS = {
  no_account: { text: 'حسابی با این ایمیل در فایرفاکس وجود ندارد.', hint: 'ایمیل را بررسی کنید یا با همان ایمیل در فایرفاکس ثبت‌نام کنید.' },
  wrong_password: { text: 'رمز عبور اشتباه است.' },
  no_password: { text: 'این حساب رمز عبور ندارد؛ از طریق صفحهٔ فایرفاکس وارد شوید یا برای آن رمز بسازید.', hint: 'با ساختن رمز می‌توانید مستقیم از داخل ARAL وارد شوید.' },
  too_many_attempts: { text: 'تلاش‌های ناموفق زیاد بود؛ کمی بعد دوباره تلاش کنید.' },
  unblock_code_rejected: { text: 'کد رفع مسدودی نادرست است.' },
  wrong_code: { text: 'کد تأیید نادرست است.' },
  wrong_totp: { text: 'کد برنامهٔ احراز هویت نادرست است.' },
  too_many_codes: { text: 'کدهای اشتباه زیاد بود؛ کمی بعد دوباره تلاش کنید.' },
  timed_out: { text: 'زمان ورود به پایان رسید. دوباره تلاش کنید.' },
  network: { text: 'اتصال شبکه برقرار نشد. اینترنت خود را بررسی کنید.' },
  dns: { text: 'آدرس سرور فایرفاکس پیدا نشد. DNS خود را بررسی کنید.' },
  blocked: { text: 'فایرفاکس این ورود را مسدود کرده است. از طریق صفحهٔ فایرفاکس وارد شوید.' },
  token_blocked: { text: 'ورود با رمز مسدود شده است. از طریق صفحهٔ فایرفاکس وارد شوید.' },
};

function loginProblemInfo(L) {
  const code = L.problem || L.errorCode || '';
  const known = LOGIN_PROBLEMS[code];
  return { code, text: known ? known.text : (L.error || 'ورود ناموفق بود. دوباره تلاش کنید.'), hint: known && known.hint ? known.hint : '' };
}

function loginStepText(L) {
  const email = L.stateEmail || L.email || 'ایمیل شما';
  switch (L.step) {
    case 'need_email_code': return `کد تأیید فرستاده‌شده به ${email} را وارد کنید.`;
    case 'need_totp': return 'کد برنامهٔ احراز هویت را وارد کنید.';
    case 'need_unblock_code': return `Mozilla این ورود را غیرعادی دید و کد رفع مسدودی به ${email} فرستاد. آن را وارد کنید.`;
    case 'need_captcha': return 'حروف داخل تصویر را وارد کنید.';
    case 'need_email_link': return `لینک تأیید فرستاده‌شده به ${email} را باز کنید، سپس «ادامه» را بزنید.`;
    default: return '';
  }
}

function loginFormHtml(L) {
  const busy = L.busy || L.starting;
  const hasAccountId = !!L.accountId;
  const showEmail = !hasAccountId && !L.passwordAccepted;
  const showPassword = !L.passwordAccepted;
  const problem = L.error ? `<div class="error-box">${esc(L.error)}</div>` : '';
  return `<div class="login-fields">
      <div class="hint">ایمیل و رمز عبور حساب فایرفاکس خود را وارد کنید.</div>
      ${problem}
      ${showEmail ? `<div class="field"><label for="loginEmail">ایمیل حساب فایرفاکس</label><input class="input ltr" id="loginEmail" data-login-field="email" type="email" inputmode="email" autocomplete="username" value="${esc(L.email)}" placeholder="name@example.com" ${busy ? 'disabled' : ''}></div>` : ''}
      ${showPassword ? `<div class="field"><label for="loginPassword">رمز عبور</label>
        <div class="input-wrap has-lead">
          <span class="input-lead">${ic('vpn_key', 's18')}</span>
          <input class="input ltr" id="loginPassword" data-login-field="password" type="${L.showPass ? 'text' : 'password'}" autocomplete="current-password" value="${esc(L.password)}" ${busy ? 'disabled' : ''}>
          <button type="button" class="icon-btn input-trail" data-act="loginTogglePassword" title="${L.showPass ? 'پنهان کردن رمز' : 'نمایش رمز'}" tabindex="-1">${ic(L.showPass ? 'visibility_off' : 'visibility', 's18')}</button>
        </div>
      </div>` : ''}
    </div>
    <div class="login-actions">
      <button type="button" class="btn btn-primary btn-lg" data-act="loginStart" ${busy ? 'disabled' : ''}>${busy ? 'در حال ورود…' : 'ورود'}</button>
      <button type="button" class="btn btn-outline" data-act="loginBrowser" ${busy ? 'disabled' : ''}>${ic('public', 's18')}ورود از طریق صفحهٔ فایرفاکس</button>
      <button type="button" class="btn btn-ghost" data-act="loginClose" ${busy ? 'disabled' : ''}>انصراف</button>
    </div>`;
}

function renderLoginModal() {
  const L = ui.login;
  if (!L) return '';
  const sub = L.stateEmail || 'با حساب فایرفاکس خود وارد شوید';
  let body = '';
  if (L.done) {
    body = `<div class="success-row">${ic('check_circle', 's28')}<div><div style="font-size:14.5px;font-weight:600">حساب آماده است</div><div class="hint">به انتهای فهرست حساب‌ها اضافه شد.</div></div></div>
      <div class="login-actions"><button type="button" class="btn btn-primary btn-lg" data-act="loginDone">انجام شد</button></div>`;
  } else if (L.step === 'cancelled') {
    body = `<div class="error-box">ورود لغو شد.</div>
      <div class="login-actions"><button type="button" class="btn btn-primary btn-lg" data-act="loginRestart">تلاش دوباره</button></div>`;
  } else if (L.step === 'failed') {
    const info = loginProblemInfo(L);
    const isNoPassword = info.code === 'no_password';
    const isNoAccount = info.code === 'no_account' && !L.accountId;
    const isBlocked = info.code === 'blocked' || info.code === 'token_blocked';
    body = `<div class="error-box">${esc(info.text)}</div>
      ${info.hint ? `<div class="hint">${esc(info.hint)}</div>` : ''}
      <div class="login-actions">
        ${isNoAccount ? `<button type="button" class="btn btn-tonal" data-act="openUrl" data-url="https://accounts.firefox.com/">${ic('open_in_new', 's18')}ساخت حساب فایرفاکس</button>` : ''}
        ${isNoPassword ? `<button type="button" class="btn btn-tonal" data-act="openUrl" data-url="https://accounts.firefox.com/reset_password/">${ic('vpn_key', 's18')}ساختن رمز</button>` : ''}
        ${isBlocked ? `<button type="button" class="btn btn-outline" data-act="loginBrowser">${ic('public', 's18')}ورود از طریق صفحهٔ فایرفاکس</button>` : ''}
        <button type="button" class="btn btn-primary btn-lg" data-act="loginRestart">تلاش دوباره</button>
        <button type="button" class="btn btn-ghost" data-act="loginClose">انصراف</button>
      </div>`;
  } else if (L.step === 'working') {
    body = `<div class="working-row"><span class="spinner"></span><span>در حال ورود…</span></div>
      ${L.message ? `<div class="hint">${esc(L.message)}</div>` : ''}
      <div class="login-actions"><button type="button" class="btn btn-ghost" data-act="loginClose">انصراف</button></div>`;
  } else if (L.step === 'need_email_code' || L.step === 'need_totp' || L.step === 'need_unblock_code' || L.step === 'need_captcha') {
    const isCaptcha = L.step === 'need_captcha';
    const numeric = L.step === 'need_email_code' || L.step === 'need_totp' || L.step === 'need_unblock_code';
    body = `<div class="hint" style="font-size:12.5px;color:var(--text)">${esc(loginStepText(L))}</div>
      ${isCaptcha ? (L.captcha && !L.captchaBroken
        ? `<img class="captcha-img" src="${esc(L.captcha)}" alt="تصویر امنیتی">`
        : `<div class="error-box">تصویر امنیتی نمایش داده نشد.</div>`) : ''}
      <form data-login-form="answer">
        <div class="field">
          <label for="loginAnswer">${isCaptcha ? 'حروف داخل تصویر' : 'کد'}</label>
          <input class="input mono ${isCaptcha ? '' : 'ltr'}" id="loginAnswer" data-login-field="value" inputmode="${isCaptcha ? 'text' : 'numeric'}" autocomplete="one-time-code" value="${esc(L.value)}" ${numeric ? 'dir="ltr" style="text-align:center;letter-spacing:3px"' : ''}>
        </div>
        <div class="login-actions">
          ${L.busy ? `<div class="working-row"><span class="spinner"></span><span>در حال بررسی…</span></div>` : `<button type="submit" class="btn btn-primary btn-lg">تأیید</button>`}
          <button type="button" class="btn btn-ghost" data-act="loginClose">انصراف</button>
        </div>
      </form>`;
  } else if (L.step === 'need_email_link') {
    body = `<div class="hint" style="font-size:12.5px;color:var(--text)">${esc(loginStepText(L))}</div>
      <div class="login-actions">
        ${L.busy ? `<div class="working-row"><span class="spinner"></span><span>در حال بررسی…</span></div>` : `<button type="button" class="btn btn-primary btn-lg" data-act="loginContinue">ادامه</button>`}
        <button type="button" class="btn btn-ghost" data-act="loginClose">انصراف</button>
      </div>`;
  } else {
    body = loginFormHtml(L);
  }
  return `<div class="overlay" data-act="overlayClick"><div class="modal login">
    <div class="modal-head">
      <div class="modal-icon">${ic('person', 's22')}</div>
      <div class="modal-head-copy"><div class="modal-title">ورود به حساب فایرفاکس</div><div class="modal-sub">${esc(sub)}</div></div>
      <button type="button" class="icon-btn" data-act="loginClose" title="بستن">${ic('close', 's20')}</button>
    </div>
    <div class="modal-body">${body}</div>
  </div></div>`;
}

function clearLoginPoll(L) {
  if (L && L.pollTimer) { clearInterval(L.pollTimer); L.pollTimer = null; }
}

function newLoginState(accountId, email) {
  return {
    id: null, email: email || '', password: '', showPass: false, value: '',
    step: null, error: null, problem: null, errorCode: '', message: '', captcha: '', captchaBroken: false,
    stateEmail: email || null, accountId: accountId || null, passwordAccepted: false,
    started: false, starting: false, busy: false, done: false, finished: false, pollTimer: null,
  };
}

function openLogin(accountId) {
  const acc = accountId ? foxAccounts().find((a) => a.id === accountId) : null;
  const L = newLoginState(acc ? acc.id : null, acc ? acc.email : '');
  ui.login = L;
  ui.modal = null;
  ui.menu = null;
  if (ui.app !== 'fox') ui.app = 'fox';
  render();
  if (!accountId) setTimeout(() => { try { document.getElementById('loginEmail')?.focus(); } catch (_) { /* ignore */ } }, 40);
  // New sign-in starts from the credentials form; "ورود دوباره" for a saved
  // account starts the core's re-sign-in flow right away.
  if (accountId) startLoginAttempt(L);
}

async function startLoginAttempt(L) {
  if (ui.login !== L) return;
  L.started = true;
  L.starting = true;
  L.busy = true;
  L.error = null;
  L.problem = null;
  L.errorCode = '';
  render();
  let res;
  try {
    res = L.accountId
      ? await api.action('foxStartSignInAgain', L.accountId)
      : await api.action('foxSignIn', L.email, L.password);
  } catch (e) {
    res = { step: 'failed', error: (e && e.message) || '', errorCode: '', finished: true };
  }
  if (ui.login !== L) return;
  L.starting = false;
  L.busy = false;
  applyLoginResult(L, res);
}

function applyLoginResult(L, j) {
  if (!j) j = {};
  const prevStep = L.step;
  if (j.id) L.id = String(j.id);
  if (j.email) L.stateEmail = j.email;
  if (typeof j.passwordAccepted === 'boolean' && j.passwordAccepted) L.passwordAccepted = true;
  if (j.captcha) L.captcha = j.captcha;
  if (j.message) L.message = j.message;
  const step = String(j.step || '');
  const validSteps = ['working', 'need_email_code', 'need_totp', 'need_unblock_code', 'need_captcha', 'need_email_link', 'done', 'failed', 'cancelled'];
  if (!validSteps.includes(step)) {
    // Account-level problem (wrong_password, no_account, ...) or unknown: treat as failed.
    L.step = 'failed';
    L.errorCode = String(j.errorCode || j.error_code || (j.step && !['finished'].includes(j.step) ? j.step : '') || '');
    L.problem = L.errorCode;
    L.error = LOGIN_PROBLEMS[L.errorCode] ? LOGIN_PROBLEMS[L.errorCode].text : (j.error || j.message || 'ورود ناموفق بود. دوباره تلاش کنید.');
    L.finished = true;
    L.busy = false;
    L.done = false;
    clearLoginPoll(L);
    render();
    return;
  }
  L.step = step;
  if (step !== prevStep) L.value = '';
  if (step === 'failed') {
    L.errorCode = String(j.errorCode || j.error_code || '');
    L.problem = L.errorCode || (j.error ? 'fallback' : '');
    L.error = LOGIN_PROBLEMS[L.errorCode] ? LOGIN_PROBLEMS[L.errorCode].text : (j.error || j.message || 'ورود ناموفق بود. دوباره تلاش کنید.');
    L.finished = !!j.finished;
  } else if (step === 'done') {
    L.done = true;
    L.finished = true;
    L.error = null;
    L.problem = null;
    clearLoginPoll(L);
  } else if (step === 'cancelled') {
    L.finished = true;
    clearLoginPoll(L);
  } else if (step === 'working') {
    L.error = null;
    L.problem = null;
    L.finished = false;
    ensureLoginPoll(L);
  } else {
    // Needs an answer / link.
    L.error = null;
    L.problem = null;
    L.finished = false;
    L.busy = false;
    L.captchaBroken = false;
    clearLoginPoll(L);
  }
  render();
  if (L.step === 'need_email_code' || L.step === 'need_captcha' || L.step === 'need_unblock_code' || L.step === 'need_totp') {
    setTimeout(() => { try { document.getElementById('loginAnswer')?.focus(); } catch (_) { /* ignore */ } }, 40);
  }
}

function ensureLoginPoll(L) {
  if (L.pollTimer) return;
  L.pollTimer = setInterval(async () => {
    if (ui.login !== L || !L.id || L.finished) { clearLoginPoll(L); return; }
    if (L.polling) return;
    L.polling = true;
    try {
      const res = await api.action('foxSignInState', L.id);
      if (ui.login === L && res) {
        const prevStep = L.step;
        L.polling = false;
        if (String(res.step || '') === L.step && L.step === 'working') {
          if (res.message) L.message = res.message;
          if (typeof res.passwordAccepted === 'boolean' && res.passwordAccepted) L.passwordAccepted = true;
          return;
        }
        if (res.step && res.step !== prevStep) applyLoginResult(L, res);
        else if (res.finished) applyLoginResult(L, res);
      }
    } catch (_) { /* keep polling */ }
    L.polling = false;
  }, 1000);
}

async function submitLoginAnswer(value) {
  const L = ui.login;
  if (!L || L.busy || !L.id) return;
  L.busy = true;
  L.value = value;
  render();
  let res;
  try { res = await api.action('foxAnswer', L.id, value); }
  catch (e) { res = { step: 'failed', error: (e && e.message) || '', errorCode: '', finished: true }; }
  if (ui.login !== L) return;
  L.busy = false;
  applyLoginResult(L, res);
}

function toLatinDigits(s) {
  return String(s || '').replace(/[۰-۹]/g, (d) => String('۰۱۲۳۴۵۶۷۸۹'.indexOf(d))).replace(/[٠-٩]/g, (d) => String('٠١٢٣٤٥٦٧٨٩'.indexOf(d)));
}

const loginActions = {
  loginTogglePassword: () => { if (ui.login) { ui.login.showPass = !ui.login.showPass; render(); setTimeout(() => { try { document.getElementById('loginPassword')?.focus(); } catch (_) { /* ignore */ } }, 20); } },
  loginStart: () => {
    const L = ui.login;
    if (!L || L.busy || L.starting) return;
    const email = String(L.email || '').trim();
    if (!L.accountId && !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email)) {
      L.error = 'ایمیل را درست وارد کنید.'; L.problem = null; L.errorCode = ''; render();
      setTimeout(() => { try { document.getElementById('loginEmail')?.focus(); } catch (_) { /* ignore */ } }, 20);
      return;
    }
    if (!String(L.password || '')) {
      L.error = 'رمز عبور را وارد کنید.'; L.problem = null; L.errorCode = ''; render();
      setTimeout(() => { try { document.getElementById('loginPassword')?.focus(); } catch (_) { /* ignore */ } }, 20);
      return;
    }
    startLoginAttempt(L);
  },
  loginSubmitAnswer: () => {
    const L = ui.login;
    if (!L || L.busy) return;
    let val = String(L.value || '').trim();
    if (!val) return;
    if (['need_email_code', 'need_totp', 'need_unblock_code'].includes(L.step)) val = toLatinDigits(val).replace(/\D/g, '');
    if (!val) { L.error = 'کد را وارد کنید.'; render(); return; }
    submitLoginAnswer(val);
  },
  loginContinue: () => {
    const L = ui.login;
    if (!L || L.busy) return;
    submitLoginAnswer('');
  },
  loginRestart: () => {
    const L = ui.login;
    if (!L) return;
    const oldId = L.id && !L.finished ? L.id : null;
    clearLoginPoll(L);
    const fresh = newLoginState(L.accountId, L.email);
    fresh.stateEmail = L.stateEmail;
    fresh.passwordAccepted = L.accountId ? true : false;
    ui.login = fresh;
    render();
    if (oldId) { try { api.action('foxCancelSignIn', oldId).catch(() => {}); } catch (_) { /* ignore */ } }
    if (fresh.accountId) startLoginAttempt(fresh);
  },
  loginBrowser: async () => {
    const L = ui.login;
    if (!L) return;
    const oldId = L.id && !L.finished ? L.id : null;
    clearLoginPoll(L);
    ui.login = null;
    render();
    if (oldId) { try { await api.action('foxCancelSignIn', oldId); } catch (_) { /* ignore */ } }
    try {
      const res = await api.action('foxBrowserLogin');
      if (res && res.done) {
        localToast('حساب فایرفاکس اضافه شد.');
        await api.action('foxSignInDone');
      }
    } catch (e) {
      localToast((e && e.message) || 'ورود از طریق صفحهٔ فایرفاکس ناموفق بود.');
    }
  },
  loginClose: () => {
    const L = ui.login;
    if (!L) return;
    clearLoginPoll(L);
    ui.login = null;
    render();
    if (L.id && !L.finished) { try { api.action('foxCancelSignIn', L.id).catch(() => {}); } catch (_) { /* ignore */ } }
  },
  loginDone: async () => {
    ui.login = null;
    render();
    try { await api.action('foxSignInDone'); } catch (_) { /* ignore */ }
    localToast('حساب فایرفاکس اضافه شد.');
  },
};

/* -------------------------------------------------------------- FOX actions */

async function saveFoxConfigUpdates(updates, toastText = 'ذخیره شد.') {
  try {
    const r = await api.action('foxSaveConfig', updates);
    if (r && r.ok) {
      ui.foxConfig = r.config;
      syncFoxConfigModels(r.config);
      localToast(toastText);
    }
  } catch (_) { /* service toasts errors */ }
  if (ui.app === 'fox' && ui.foxTab === 3) render();
}

async function loadFoxConfig(force) {
  if (ui.foxConfigLoading) return;
  ui.foxConfigLoading = true;
  if (force) { ui.foxConfigLoaded = false; await Promise.resolve(); }
  let cfg = null;
  try { cfg = await api.action('foxCoreConfig'); } catch (_) { cfg = null; }
  ui.foxConfigLoading = false;
  ui.foxConfigLoaded = true;
  if (cfg && typeof cfg === 'object') { ui.foxConfig = cfg; syncFoxConfigModels(cfg); }
  else { ui.foxConfig = null; }
  if (ui.app === 'fox' && ui.foxTab === 3) render();
}

const foxActions = {
  foxRetryStart: () => api.action('foxRetryStart'),
  foxRefresh: () => api.action('foxRefresh'),
  toggleConnect: async () => {
    if (state.connState === 'DISCONNECTED') {
      if (!foxAccounts().length) { openLogin(); return; }
      await api.action('selectProfile', 'fox');
      await api.action('connect');
    } else {
      await api.action('disconnect');
    }
  },
  foxGoAccounts: () => { ui.app = 'fox'; ui.foxTab = 2; ui.menu = null; ui.resetScroll = true; render(); afterRender(); },
  foxGoServers: () => { ui.app = 'fox'; ui.foxTab = 1; ui.menu = null; ui.resetScroll = true; render(); afterRender(); api.action('foxRefresh').catch(() => {}); },
  foxGoHome: () => { ui.app = 'fox'; ui.foxTab = 0; ui.menu = null; ui.resetScroll = true; render(); afterRender(); },
  openLogin: (el) => openLogin(el.dataset.id || null),
  clearFoxQuery: () => { ui.foxQuery = ''; render(); setTimeout(() => { try { document.getElementById('foxSearch')?.focus(); } catch (_) { /* ignore */ } }, 20); },
  foxSetSort: (el) => { ui.menu = null; ui.foxSortMode = Number(el.dataset.mode) || 0; render(); },
  foxPingAll: () => api.action('foxTestLocations', true),
  foxSelectLocation: (el) => {
    const code = el.dataset.code || '';
    const isRec = el.dataset.recommended === '1';
    api.action('foxSetLocation', isRec ? '' : code);
  },
  foxToggleAccount: (el) => {
    const acc = foxAccounts().find((a) => a.id === el.dataset.id);
    if (acc) api.action('foxSetEnabled', acc.id, !acc.enabled);
  },
  foxAskDeleteAccount: (el) => {
    const acc = foxAccounts().find((a) => a.id === el.dataset.id);
    if (!acc) return;
    ui.modal = { type: 'deleteAccount', id: acc.id, email: acc.email };
    render();
  },
  foxDeleteAccountConfirm: (el) => { ui.modal = null; render(); api.action('foxRemoveAccount', el.dataset.id); },
  closeModal: () => { ui.modal = null; render(); },
  foxActivate: (el) => api.action('foxActivate', el.dataset.id),
  foxRefreshAccount: (el) => api.action('foxRefreshAccount', el.dataset.id),
  foxSignInAgain: (el) => openLogin(el.dataset.id),
  foxReloadConfig: () => { ui.foxConfig = null; ui.foxConfigLoaded = false; loadFoxConfig(false); render(); },
  foxOpenChoice: (el) => { const k = el.dataset.menu; ui.menu = ui.menu === k ? null : k; render(); },
  foxPickChoice: async (el) => {
    const field = el.dataset.field;
    const value = el.dataset.value;
    ui.menu = null;
    const cfg = ui.foxConfig || {};
    if (field === 'transport') {
      render();
      await saveFoxConfigUpdates([{ path: ['proxy', 'transport'], value }]);
      return;
    }
    if (field === 'ip') {
      render();
      await saveFoxConfigUpdates([{ path: ['proxy', 'ip_version'], value }]);
      return;
    }
    if (field === 'dns') {
      if (value === 'custom') {
        ui.customDns = true;
        ui.dnsPreset = 'custom';
        render();
        return;
      }
      const servers = (FOX_DNS_PRESETS[value] || []).slice();
      ui.dnsText = servers.join('\n');
      ui.dnsPreset = value;
      ui.customDns = false;
      render();
      await saveFoxConfigUpdates([{ path: ['dns', 'servers'], value: servers }]);
      return;
    }
    render();
  },
  foxSaveMtu: async () => {
    const text = String(ui.mtuText || '').trim();
    let value = 0;
    if (text !== '') {
      if (!/^\d+$/.test(text)) { localToast('MTU باید بین ۱۲۸۰ تا ۹۰۰۰ باشد.'); return; }
      value = parseInt(text, 10);
      if (value < 1280 || value > 9000) { localToast('MTU باید بین ۱۲۸۰ تا ۹۰۰۰ باشد.'); return; }
    }
    await saveFoxConfigUpdates([{ path: ['tun', 'mtu'], value }]);
  },
  foxSaveDns: async () => {
    const servers = String(ui.dnsText || '').split(/[\n,]/).map((s) => s.trim()).filter(Boolean);
    ui.dnsPreset = detectDnsPreset(servers);
    await saveFoxConfigUpdates([{ path: ['dns', 'servers'], value: servers }]);
  },
  foxSwitch: async (el) => {
    const field = el.dataset.field;
    const cfg = ui.foxConfig || {};
    if (field === 'darkTheme') { api.action('toggleTheme'); return; }
    if (field === 'dnsFallback') {
      const cur = boolAt(cfg, ['dns', 'fallback_to_system'], true);
      await saveFoxConfigUpdates([{ path: ['dns', 'fallback_to_system'], value: !cur }]);
      return;
    }
    if (field === 'routingOn') {
      const cur = boolAt(cfg, ['routing', 'enabled'], true);
      await saveFoxConfigUpdates([{ path: ['routing', 'enabled'], value: !cur }]);
      return;
    }
    if (field === 'blockAds') {
      const rules = listAt(cfg, ['routing', 'block']);
      const has = rules.some((r) => String(r).toLowerCase() === FOX_ADS_RULE);
      const next = has ? rules.filter((r) => String(r).toLowerCase() !== FOX_ADS_RULE) : rules.concat([FOX_ADS_RULE]);
      await saveFoxConfigUpdates([{ path: ['routing', 'block'], value: next }]);
      return;
    }
    if (field === 'resolveDomains') {
      const cur = boolAt(cfg, ['routing', 'resolve_domains'], false);
      await saveFoxConfigUpdates([{ path: ['routing', 'resolve_domains'], value: !cur }]);
      return;
    }
  },
  foxResetAll: async () => {
    try {
      const ok = await api.action('foxResetConfig');
      if (ok) {
        ui.foxConfig = null;
        ui.foxConfigLoaded = false;
        ui.menu = null;
        await loadFoxConfig(false);
        localToast('تنظیمات FOX بازنشانی شد.');
      }
    } catch (_) { /* ignore */ }
  },
  openFoxLogs: async () => {
    ui.modal = { type: 'foxLogs', entries: null };
    render();
    let entries = [];
    try { entries = await api.action('foxLogs'); } catch (_) { entries = []; }
    if (ui.modal && ui.modal.type === 'foxLogs') { ui.modal.entries = Array.isArray(entries) ? entries : []; render(); }
  },
};

/* ----------------------------------------------------------------- lifecycle */

function applyTheme() {
  if (!state) return;
  document.documentElement.setAttribute('data-theme', state.settings && state.settings.darkTheme ? 'dark' : 'light');
}

function afterRender() {
  if (!state) return;
  drawGraph();
  if (ui.app === 'aral' && ui.aralTab === 2) {
    const { buckets } = usageBuckets(state.usage || [], ui.usageRange);
    animateUsageChart(buckets);
  }
  const captcha = document.querySelector('.captcha-img');
  if (captcha) {
    captcha.addEventListener('error', () => {
      if (ui.login) { ui.login.captchaBroken = true; render(); }
    }, { once: true });
  }
  if (ui.app === 'fox') {
    if (!ui.login) {
      const fox = state.fox || {};
      if (ui.foxTab === 1) {
        const sig = `${fox.running}|${(fox.locations || []).length}|${fox.lastPingAt || 0}`;
        if (fox.running && (fox.locations || []).length && !fox.pinging && ui.foxAutoSig !== sig) {
          ui.foxAutoSig = sig;
          api.action('foxAutoPing').catch(() => {});
        }
      } else if (ui.foxTab === 2) {
        const accounts = fox.accounts || [];
        const sig = `${fox.running}|${accounts.length}|${accounts.map((a) => (a.usage && a.usage.checkedAt) || '').join(',')}`;
        if (fox.running && accounts.length && ui.foxQuotaSig !== sig) {
          ui.foxQuotaSig = sig;
          api.action('foxRefreshQuotasIfStale').catch(() => {});
        }
      } else if (ui.foxTab === 3) {
        if (fox.running && !ui.foxConfigLoaded && !ui.foxConfigLoading) loadFoxConfig(false);
      }
    }
  }
}

function loginKeys(e) {
  // Enter inside the credential form starts sign-in; Enter inside the answer form submits it.
  const t = e.target;
  if (!t || t.tagName !== 'INPUT') return;
  if (e.key === 'Enter' && t.id === 'loginEmail') { e.preventDefault(); const p = document.getElementById('loginPassword'); if (p) p.focus(); else loginActions.loginStart(); }
  else if (e.key === 'Enter' && t.id === 'loginPassword') { e.preventDefault(); loginActions.loginStart(); }
  else if (e.key === 'Enter' && t.id === 'loginAnswer') { e.preventDefault(); loginActions.loginSubmitAnswer(); }
}

async function boot() {
  if (!api) {
    const root = document.getElementById('root');
    if (root) root.innerHTML = '<div class="empty-state" style="height:100vh"><div>اتصال برنامه برقرار نشد.</div></div>';
    return;
  }
  bindEvents();
  const root = document.getElementById('root');
  if (root) {
    root.addEventListener('keydown', loginKeys);
    root.addEventListener('submit', (e) => {
      const f = e.target && e.target.dataset ? e.target.dataset.loginForm : null;
      if (f === 'answer') { e.preventDefault(); loginActions.loginSubmitAnswer(); }
    });
  }
  api.onState((s) => {
    if (!s) return;
    state = s;
    applyTheme();
    render();
    afterRender();
  });
  api.onTick((t) => { if (t) updateTickDom(t); });
  api.onToast((text) => localToast(text));
  let s = null;
  let lastErr = null;
  for (let attempt = 0; attempt < 10 && !s; attempt++) {
    try { s = await api.getState(); } catch (e) { lastErr = e; await new Promise((r) => setTimeout(r, 300)); }
  }
  if (!s) throw lastErr || new Error('state is not ready');
  state = s;
  applyTheme();
  render();
  afterRender();
}

boot().catch((err) => {
  const root = document.getElementById('root');
  if (root) root.innerHTML = `<div class="empty-state" style="height:100vh"><div>خطا در بارگذاری برنامه:<br>${esc((err && err.message) || err)}</div></div>`;
});
