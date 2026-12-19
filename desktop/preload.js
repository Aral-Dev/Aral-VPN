'use strict';

const { contextBridge, ipcRenderer } = require('electron');

contextBridge.exposeInMainWorld('aral', {
  isDesktop: true,
  getState: () => ipcRenderer.invoke('aral:getState'),
  action: (method, ...args) => ipcRenderer.invoke('aral:action', method, args),
  onState: (cb) => { ipcRenderer.on('app:state', (_event, snap) => cb(snap)); },
  onTick: (cb) => { ipcRenderer.on('app:tick', (_event, tick) => cb(tick)); },
  onToast: (cb) => { ipcRenderer.on('app:toast', (_event, text) => cb(text)); },
  minimize: () => ipcRenderer.send('win:minimize'),
  maximize: () => ipcRenderer.send('win:maximize'),
  close: () => ipcRenderer.send('win:close'),
});
