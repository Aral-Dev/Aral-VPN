'use strict';

const { app, BrowserWindow, ipcMain, dialog, shell, clipboard, Menu, Tray, nativeImage } = require('electron');
const path = require('path');
const fs = require('fs');
const { DesktopService } = require('./src/service');
const { ensureCores } = require('./src/cores');

const isDev = !app.isPackaged;
const version = require('./package.json').version;

if (process.env.ARAL_NO_SANDBOX === '1') {
  app.commandLine.appendSwitch('no-sandbox');
}
app.setName('ARAL VPN');

let mainWindow = null;
let splashWindow = null;
let service = null;
let tray = null;
let quitting = false;
let activeFoxLogin = null;

const gotLock = app.requestSingleInstanceLock();
if (!gotLock) {
  app.quit();
} else {
  app.on('second-instance', () => {
    if (mainWindow) {
      if (mainWindow.isMinimized()) mainWindow.restore();
      mainWindow.show();
      mainWindow.focus();
    }
  });
}

function platformName() {
  return process.platform === 'linux' ? 'linux' : process.platform === 'win32' ? 'win' : 'mac';
}

function appendLog(line) {
  try {
    const dir = dataDir();
    fs.mkdirSync(dir, { recursive: true });
    fs.appendFileSync(path.join(dir, 'aral-desktop.log'), `${line}\n`);
  } catch (_) { /* ignore */ }
}

function showSplash() {
  try {
    splashWindow = new BrowserWindow({
      width: 420, height: 250, frame: false, resizable: false, show: true, skipTaskbar: true,
      backgroundColor: '#0a0a0b', title: 'ARAL VPN',
      webPreferences: { sandbox: false, contextIsolation: true, nodeIntegration: false },
    });
    const html = `<!doctype html><html lang="fa" dir="rtl"><head><meta charset="utf-8"><style>
      html,body{height:100%;margin:0;background:#0a0a0b;color:#f3ebe1;font-family:Tahoma,'Segoe UI',sans-serif;display:flex;align-items:center;justify-content:center}
      .box{text-align:center;padding:24px}.title{font-size:24px;letter-spacing:.5px;color:#d7b99a;direction:ltr;font-weight:700}
      .sub{font-size:12px;color:#a89d90;margin-top:10px;line-height:1.9}
      .spin{width:26px;height:26px;border-radius:50%;border:2.5px solid #3a332c;border-top-color:#d7b99a;margin:18px auto 0;animation:sp 0.8s linear infinite}
      @keyframes sp{to{transform:rotate(360deg)}}
    </style></head><body><div class="box"><div class="title">ARAL VPN</div>
    <div class="sub">در حال آماده‌سازی هسته‌ها…<br>در اولین اجرا، هسته‌های Xray و FOX از مخزن برنامه دریافت می‌شوند.</div><div class="spin"></div></div></body></html>`;
    splashWindow.loadURL('data:text/html;charset=utf-8,' + encodeURIComponent(html));
    splashWindow.on('closed', () => { splashWindow = null; });
  } catch (_) {
    splashWindow = null;
  }
}

function closeSplash() {
  try { if (splashWindow && !splashWindow.isDestroyed()) splashWindow.close(); } catch (_) { /* ignore */ }
  splashWindow = null;
}

function dataDir() {
  return process.env.ARAL_DATA_DIR || app.getPath('userData');
}

function sendToRenderer(channel, payload) {
  if (mainWindow && !mainWindow.isDestroyed() && !mainWindow.webContents.isDestroyed()) {
    try { mainWindow.webContents.send(channel, payload); } catch (_) { /* ignore */ }
  }
}

function createWindow() {
  mainWindow = new BrowserWindow({
    width: 1240,
    height: 820,
    minWidth: 1000,
    minHeight: 680,
    show: false,
    frame: false,
    backgroundColor: '#000000',
    title: 'ARAL VPN',
    icon: path.join(__dirname, 'assets', 'icon.png'),
    webPreferences: {
      preload: path.join(__dirname, 'preload.js'),
      contextIsolation: true,
      nodeIntegration: false,
      sandbox: false,
      spellcheck: false,
    },
  });
  mainWindow.setMenuBarVisibility(false);
  mainWindow.loadFile(path.join(__dirname, 'renderer', 'index.html'));
  mainWindow.once('ready-to-show', () => {
    closeSplash();
    mainWindow.show();
  });
  mainWindow.on('closed', () => { mainWindow = null; });
}

// ------------------------------------------------------------ Fox browser login

const FOX_LOGIN_UA = 'Mozilla/5.0 (X11; Linux x86_64; rv:145.0) Gecko/20100101 Firefox/145.0';
const FOX_LOGIN_URL = 'https://accounts.firefox.com/?context=fx_desktop_v3&service=sync&action=email';

function openFoxBrowserLogin() {
  return new Promise(async (resolve) => {
    if (!service) return resolve({ done: false });
    if (activeFoxLogin) {
      try { activeFoxLogin.win.focus(); } catch (_) { /* ignore */ }
      return resolve({ done: false, busy: true });
    }
    const address = await service.foxBrowserProxyOpen();
    const win = new BrowserWindow({
      parent: mainWindow || undefined,
      width: 540,
      height: 780,
      title: 'ورود به حساب فایرفاکس',
      autoHideMenuBar: true,
      backgroundColor: '#ffffff',
      icon: path.join(__dirname, 'assets', 'icon.png'),
      webPreferences: {
        preload: path.join(__dirname, 'fox-login-preload.js'),
        contextIsolation: true,
        nodeIntegration: false,
        sandbox: false,
        partition: `foxlogin-${Date.now()}`,
      },
    });
    let finished = false;
    let signing = false;
    let lastToken = '';
    let resolveDone = (value) => { if (!finished) { finished = true; resolve(value); } };

    if (address) {
      try {
        // The core's sign-in proxy is an HTTP proxy that forwards through Firefox's own path.
        await win.webContents.session.setProxy({ proxyRules: `http://${address}` });
      } catch (_) { /* direct if proxy cannot be set */ }
    }
    win.webContents.setUserAgent(FOX_LOGIN_UA);

    const reply = (id, messageId, command, data) => {
      const js = `window.__aralReply && window.__aralReply(${JSON.stringify(id)}, ${JSON.stringify(messageId)}, ${JSON.stringify(command)}, ${JSON.stringify(data)})`;
      win.webContents.executeJavaScript(js).catch(() => {});
    };

    const signInWithSession = async (email, token) => {
      if (signing || token === lastToken) return;
      lastToken = token;
      signing = true;
      try {
        const res = await service.foxBrowserSignIn(email, token);
        if (res && res.done) {
          service.toast('حساب فایرفاکس اضافه شد.');
          window && win.close();
          resolveDone({ done: true });
        } else {
          service.toast('ورود ناموفق بود. دوباره تلاش کنید.');
          signing = false;
        }
      } catch (e) {
        service.toast('ورود ناموفق بود. دوباره تلاش کنید.');
        signing = false;
      }
    };

    const onMessage = (raw) => {
      let root;
      try { root = JSON.parse(raw); } catch (_) { return; }
      if (root.kind !== 'webchannel' || !root.detail || !root.detail.message) return;
      const detail = root.detail;
      const msg = detail.message;
      const command = msg.command;
      if (command === 'fxaccounts:fxa_status') {
        reply(detail.id, msg.messageId, command, { capabilities: {}, signedInUser: null });
      } else if (command === 'fxaccounts:can_link_account') {
        reply(detail.id, msg.messageId, command, { ok: true });
      } else if (command === 'fxaccounts:login' || command === 'fxaccounts:oauth_login') {
        let data = msg.data;
        if (typeof data === 'string') { try { data = JSON.parse(data); } catch (_) { data = null; } }
        if (!data) return;
        const token = String(data.sessionToken || data.token || '').trim().toLowerCase();
        if (!/^[0-9a-f]{64}$/.test(token)) return;
        signInWithSession(String(data.email || '').trim(), token);
      }
    };

    activeFoxLogin = { win, onMessage };
    win.webContents.on('did-finish-load', () => {
      // The preload installs the WebChannel hook; this is a second try after navigations.
      win.webContents.executeJavaScript('window.dispatchEvent(new Event("aral:page-ready"))').catch(() => {});
    });
    win.on('closed', () => {
      activeFoxLogin = null;
      try { service.foxBrowserProxyClose().catch(() => {}); } catch (_) { /* ignore */ }
      resolveDone({ done: false });
    });
    win.loadURL(FOX_LOGIN_URL).catch(() => {
      service.toast('صفحهٔ ورود فایرفاکس باز نشد.');
    });
  });
}

ipcMain.on('fox-login:webchannel', (event, raw) => {
  if (activeFoxLogin && event.sender === activeFoxLogin.win.webContents) {
    activeFoxLogin.onMessage(raw);
  }
});

// ----------------------------------------------------------------------- IPC

function registerIpc() {
  ipcMain.handle('aral:getState', () => (service ? service.snapshot() : null));
  ipcMain.handle('aral:action', async (_event, method, args) => {
    if (!service) throw new Error('Service is not ready');
    if (method === 'foxBrowserLogin') return openFoxBrowserLogin();
    if (method === 'copyText') {
      clipboard.writeText(String((args && args[0]) || ''));
      return true;
    }
    if (method === 'readClipboard') {
      return clipboard.readText();
    }
    if (method === 'qrDataUrl') {
      const text = String((args && args[0]) || '');
      const QRCode = require('qrcode');
      return QRCode.toDataURL(text, { margin: 1, width: 440, color: { dark: '#171310', light: '#FFFFFF' } });
    }
    return service.action(method, args || []);
  });
  ipcMain.on('win:minimize', () => { if (mainWindow) mainWindow.minimize(); });
  ipcMain.on('win:maximize', () => {
    if (!mainWindow) return;
    if (mainWindow.isMaximized()) mainWindow.unmaximize(); else mainWindow.maximize();
  });
  ipcMain.on('win:close', () => { if (mainWindow) mainWindow.close(); });
}

// ---------------------------------------------------------------------- Tray

function setupTray() {
  try {
    const iconPath = path.join(__dirname, 'assets', 'icon.png');
    const img = nativeImage.createFromPath(iconPath);
    if (img.isEmpty()) return;
    tray = new Tray(img.resize({ width: 24, height: 24 }));
    tray.setToolTip('ARAL VPN');
    tray.setContextMenu(Menu.buildFromTemplate([
      { label: 'نمایش ARAL VPN', click: () => { if (mainWindow) { mainWindow.show(); mainWindow.focus(); } } },
      { type: 'separator' },
      { label: 'خروج', click: () => { app.quit(); } },
    ]));
    tray.on('click', () => { if (mainWindow) { mainWindow.show(); mainWindow.focus(); } });
  } catch (_) {
    // Tray needs libappindicator on some Linux desktops; the app works without it.
    tray = null;
  }
}

// ------------------------------------------------------------------ lifecycle

async function startService() {
  const coreDir = path.join(dataDir(), 'bin');
  const fallbackDirs = app.isPackaged
    ? [path.join(process.resourcesPath, 'bin')]
    : [path.join(__dirname, 'bin', platformName())];
  const coreResult = await ensureCores({ binDir: coreDir, fallbackDirs, log: appendLog }).catch((e) => {
    appendLog(`[cores] unexpected error: ${e.message}`);
    return { ok: false, error: e.message };
  });
  if (!coreResult.ok) {
    appendLog(`[cores] missing cores (${(coreResult.missing || []).join(', ')}): ${coreResult.error || ''}`);
  }
  const exe = process.platform === 'win32' ? '.exe' : '';
  service = new DesktopService({
    dataDir: dataDir(),
    xrayBin: process.env.ARAL_XRAY_BIN || path.join(coreDir, `xray${exe}`),
    foxBin: process.env.ARAL_FOX_BIN || path.join(coreDir, `fox-core${exe}`),
    version,
    onState: (snap) => sendToRenderer('app:state', snap),
    onTick: (tick) => sendToRenderer('app:tick', tick),
    onToast: (text) => sendToRenderer('app:toast', text),
    openExternal: (url) => shell.openExternal(url),
    saveFile: async (defaultName, text) => {
      const res = await dialog.showSaveDialog(mainWindow, {
        defaultPath: defaultName,
        filters: [{ name: 'Text', extensions: ['txt'] }],
      });
      if (res.canceled || !res.filePath) return false;
      fs.writeFileSync(res.filePath, text, 'utf8');
      return true;
    },
    log: appendLog,
  });
  await service.init();
  if (!coreResult.ok) {
    service.toast('هسته‌های برنامه دانلود نشدند. اینترنت را بررسی کنید و برنامه را دوباره باز کنید.');
  }
}

app.whenReady().then(async () => {
  registerIpc();
  // Start the backend before the window so the first getState() always has a snapshot.
  // On the first run this may download the cores from the repository.
  showSplash();
  await startService();
  createWindow();
  setupTray();
  if (process.env.ARAL_START_MINIMIZED === '1') mainWindow?.hide();

  app.on('activate', () => {
    if (BrowserWindow.getAllWindows().length === 0) createWindow();
  });
});

app.on('window-all-closed', () => {
  if (process.platform !== 'darwin') app.quit();
});

app.on('before-quit', (e) => {
  if (quitting) return;
  quitting = true;
  e.preventDefault();
  const finish = async () => {
    try { if (activeFoxLogin) { try { activeFoxLogin.win.destroy(); } catch (_) { /* ignore */ } } } catch (_) { /* ignore */ }
    try { if (service) await service.dispose(); } catch (_) { /* ignore */ }
    app.exit(0);
  };
  Promise.race([finish(), new Promise((r) => setTimeout(r, 3500))]).finally(() => app.exit(0));
});

for (const sig of ['SIGINT', 'SIGTERM']) {
  process.on(sig, () => app.quit());
}

module.exports = { version };
