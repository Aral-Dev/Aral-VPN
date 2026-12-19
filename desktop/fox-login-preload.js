'use strict';

/**
 * Preload for the Firefox Accounts sign-in window.  Installs the same
 * WebChannel hook the Android WebView uses, forwards the page's messages to
 * the main process, and listens for the page's reply function.
 */

const { ipcRenderer } = require('electron');

const HOOK_JS = `
(function () {
  if (window.__aralFoxHooked) return;
  window.__aralFoxHooked = true;
  var send = function (o) {
    try { window.postMessage({ __aralFox: true, raw: JSON.stringify(o) }, '*'); } catch (e) {}
  };
  var onChannel = function (e) {
    var d = e.detail;
    if (typeof d === 'string') { try { d = JSON.parse(d); } catch (err) { return; } }
    if (d && d.message) send({ kind: 'webchannel', detail: d });
  };
  window.addEventListener('WebChannelMessageToChrome', onChannel);
  document.addEventListener('WebChannelMessageToChrome', onChannel);
  window.__aralReply = function (id, messageId, command, data) {
    var detail = { id: id, message: { messageId: messageId, command: command, data: data } };
    window.dispatchEvent(new CustomEvent('WebChannelMessageToContent', { detail: detail }));
    document.dispatchEvent(new CustomEvent('WebChannelMessageToContent', { detail: detail }));
  };
})();
`;

window.addEventListener('message', (event) => {
  const data = event.data;
  if (!data || data.__aralFox !== true || typeof data.raw !== 'string') return;
  ipcRenderer.send('fox-login:webchannel', data.raw);
});

try {
  // Execute inside the page's main world (preload shares the DOM but not the JS heap).
  const { webFrame } = require('electron');
  if (webFrame && typeof webFrame.executeJavaScript === 'function') {
    webFrame.executeJavaScript(HOOK_JS).catch(() => {});
  }
} catch (_) { /* ignore */ }
