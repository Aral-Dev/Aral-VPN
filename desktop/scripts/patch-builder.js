'use strict';

/**
 * Makes electron-builder's NSIS target work on Linux without Wine.
 *
 * The stock NSIS target runs the freshly built installer under Wine to make it
 * write out its uninstaller. electron-builder already ships a pure-JS
 * UninstallerReader (used on macOS) that extracts the same uninstaller from the
 * installer file, so on Linux we use that instead. The patch is idempotent and
 * runs from `npm install` (postinstall).
 */

const fs = require('fs');
const path = require('path');

const target = path.join(__dirname, '..', 'node_modules', 'app-builder-lib', 'out', 'targets', 'nsis', 'NsisTarget.js');

const MARKER = 'process.platform === "linux" && await nsisUtil_1.UninstallerReader.exec';

const FROM = `        else {\n            const wineVm = new WineVm_1.WineVmManager((_a = packager.config.toolsets) === null || _a === void 0 ? void 0 : _a.wine);\n            await wineVm.exec(installerPath, [], { env: { __COMPAT_LAYER: "RunAsInvoker" } });\n        }`;

const TO = `        else if (process.platform === "linux" && await nsisUtil_1.UninstallerReader.exec(installerPath, uninstallerPath).then(() => true, (e) => { console.warn("[patch-builder] UninstallerReader failed, need wine:", e.message); return false; })) {\n            // uninstaller extracted without Wine\n        }\n        else {\n            const wineVm = new WineVm_1.WineVmManager((_a = packager.config.toolsets) === null || _a === void 0 ? void 0 : _a.wine);\n            await wineVm.exec(installerPath, [], { env: { __COMPAT_LAYER: "RunAsInvoker" } });\n        }`;

function main() {
  if (!fs.existsSync(target)) {
    // Dependencies are not installed yet or electron-builder layout changed.
    return;
  }
  const src = fs.readFileSync(target, 'utf8');
  if (src.includes(MARKER)) return; // already patched
  if (!src.includes(FROM)) {
    console.warn('[patch-builder] NsisTarget.js did not match the expected pattern; Wine-free NSIS build is not enabled.');
    return;
  }
  fs.writeFileSync(target, src.replace(FROM, TO));
  console.log('[patch-builder] enabled Wine-free NSIS uninstaller extraction for Linux');
}

main();
