'use strict';

/**
 * afterPack hook: trims the Windows package so the NSIS installer stays under
 * GitHub's 100 MB file limit. Only files ARAL VPN never loads are removed;
 * the app is a plain HTML/CSS/JS window and uses no WebGPU, no <audio>/<video>
 * and no WebGL. Rendering uses the same ANGLE/D3D11 files as normal Electron
 * (libEGL.dll / libGLESv2.dll / d3dcompiler_47.dll are kept).
 *
 *  - locales other than English and Persian (electronLanguages also does this,
 *    this is a safety net);
 *  - dxcompiler.dll            DirectX shader compiler for WebGPU (Dawn);
 *  - vk_swiftshader.dll,
 *    vulkan-1.dll,
 *    vk_swiftshader_icd.json   software Vulkan fallback for WebGL/WebGPU;
 *  - ffmpeg.dll                media pipeline for <audio>/<video>;
 *  - electron_wer.dll          Windows Error Reporting helper.
 *
 * License files (LICENSE.electron.txt, LICENSES.chromium.html) are kept.
 */

const fs = require('fs');
const path = require('path');

const KEEP_LOCALES = new Set(['en-US.pak', 'fa.pak']);
const DROP = new Set([
  'dxcompiler.dll',
  'vk_swiftshader.dll',
  'vulkan-1.dll',
  'vk_swiftshader_icd.json',
  'ffmpeg.dll',
  'electron_wer.dll',
]);

exports.default = async function afterPack(context) {
  if (context.electronPlatformName !== 'win32') return;
  const dir = context.appOutDir;

  const localesDir = path.join(dir, 'locales');
  if (fs.existsSync(localesDir)) {
    for (const name of fs.readdirSync(localesDir)) {
      if (name.endsWith('.pak') && !KEEP_LOCALES.has(name)) {
        try { fs.unlinkSync(path.join(localesDir, name)); } catch (_) { /* ignore */ }
      }
    }
  }

  for (const name of DROP) {
    const p = path.join(dir, name);
    if (fs.existsSync(p)) {
      try { fs.unlinkSync(p); } catch (_) { /* ignore */ }
    }
  }
};
