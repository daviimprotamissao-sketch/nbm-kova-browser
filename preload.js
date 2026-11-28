const { contextBridge, ipcRenderer } = require('electron');
// A API so existe em paginas internas do Kova (file://), nunca em sites externos.
if (location.protocol === 'file:') {
  contextBridge.exposeInMainWorld('kova', {
    platform: process.platform,
    call: (cmd, arg) => ipcRenderer.invoke('kova', cmd, arg),
    on: (ch, fn) => ipcRenderer.on(ch, (_e, d) => fn(d)),
  });
}
