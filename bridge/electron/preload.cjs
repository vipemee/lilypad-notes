'use strict';
const { contextBridge, ipcRenderer } = require('electron');

const ask = (name) => (...args) => ipcRenderer.invoke(name, ...args);
contextBridge.exposeInMainWorld('bridge', {
  texts: ask('texts'), state: ask('state'), murena: ask('murena'), plain: ask('plain'), pair: ask('pair'),
  allow: ask('allow'), open: ask('open'), unpair: ask('unpair'), remove: ask('remove'),
  onState: (tell) => ipcRenderer.on('state', (_, state) => tell(state)),
});
