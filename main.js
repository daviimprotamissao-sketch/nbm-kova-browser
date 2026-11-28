const { app, BrowserWindow, WebContentsView, ipcMain, session, Menu, net, dialog, shell, nativeTheme, clipboard } = require('electron');
const path = require('path');
const fs = require('fs');
const { pathToFileURL } = require('url');

// ---------- codecs extras e aceleracao de video ----------
// H.264/AAC/MP3 ja vem no Chromium do Electron. Aqui ligamos HEVC (H.265) e decodificacao por hardware.
app.commandLine.appendSwitch('enable-features', [
  'PlatformHEVCDecoderSupport', 'VaapiVideoDecodeLinuxGL', 'VaapiVideoEncoder',
  'AcceleratedVideoDecodeLinuxGL', 'AcceleratedVideoDecodeLinuxZeroCopyGL',
].join(','));
app.commandLine.appendSwitch('ignore-gpu-blocklist');
app.commandLine.appendSwitch('enable-gpu-rasterization');
app.commandLine.appendSwitch('enable-zero-copy');
app.setAppUserModelId('app.kova.browser');

const TAB_H = 40, TOOL_H = 46, CHROME_H = TAB_H + TOOL_H;
const UI = path.join(__dirname, 'ui');
const UI_URL = pathToFileURL(UI).href;
const ui = n => pathToFileURL(path.join(UI, n)).href;
const NEWTAB = ui('newtab.html');
const ICON = path.join(__dirname, 'resources', 'icon.png');
const INTERNAL = {
  newtab: NEWTAB, history: ui('history.html'), downloads: ui('downloads.html'), settings: ui('settings.html'),
};
for (const s of ['accounts', 'appearance', 'privacy', 'extensions', 'codecs', 'about']) INTERNAL[s] = ui('settings.html') + '#' + s;

const ENGINES = {
  duckduckgo: 'https://duckduckgo.com/?q=', brave: 'https://search.brave.com/search?q=',
  startpage: 'https://www.startpage.com/do/search?q=', google: 'https://www.google.com/search?q=',
  bing: 'https://www.bing.com/search?q=',
};
const ENGINE_NAMES = { duckduckgo: 'DuckDuckGo', brave: 'Brave', startpage: 'Startpage', google: 'Google', bing: 'Bing' };
const DEFAULTS = {
  theme: 'system', accent: '#7c5cff', searchEngine: 'duckduckgo',
  blockAds: true, blockThirdPartyCookies: true, sendDNT: true, animations: true,
};
const GROUP_COLORS = ['#7c5cff', '#2196f3', '#2e9e5b', '#ff7043', '#e91e8c', '#f5b400'];

const ctxs = new Set();          // janelas
const byWC = new Map();          // webContents.id -> ctx
const blocked = new Set();
const downloads = [];
const dlItems = new Map();
let dlSeq = 0, ctxSeq = 0, lastCtx = null, cosmetic = '';

// ---------- armazenamento ----------
const dataPath = (...p) => path.join(app.getPath('userData'), ...p);
const rd = (f, d) => { try { return JSON.parse(fs.readFileSync(f, 'utf8')); } catch { return d; } };
const wr = (f, v) => { fs.mkdirSync(path.dirname(f), { recursive: true }); fs.writeFileSync(f, JSON.stringify(v, null, 2)); };

let accounts, lastAccount;
const FILES = { settings: 'settings.json', bookmarks: 'bookmarks.json', history: 'history.json', exts: 'extensions.json' };
const profiles = new Map();
function prof(id) {
  if (!profiles.has(id)) {
    const dir = dataPath('profiles', id);
    profiles.set(id, {
      id, dir,
      settings: { ...DEFAULTS, ...rd(path.join(dir, FILES.settings), {}) },
      bookmarks: rd(path.join(dir, FILES.bookmarks), []),
      history: rd(path.join(dir, FILES.history), []),
      exts: rd(path.join(dir, FILES.exts), []),
    });
  }
  return profiles.get(id);
}
const saveP = (p, k) => wr(path.join(p.dir, FILES[k]), p[k]);
let histTimer;
const saveHistLater = p => { clearTimeout(histTimer); histTimer = setTimeout(() => saveP(p, 'history'), 2000); };
const saveAccounts = () => wr(dataPath('accounts.json'), { list: accounts, last: lastAccount });

// ---------- bloqueio de anuncios/rastreadores ----------
function addHosts(text) {
  for (const line of text.split('\n')) {
    const l = line.trim();
    if (!l || l[0] === '#') continue;
    const p = l.split(/\s+/);
    const h = (p.length > 1 ? p[1] : p[0]).toLowerCase();
    if (h && h !== 'localhost' && h !== '0.0.0.0' && !h.includes('/')) blocked.add(h);
  }
}
async function loadBlocklist() {
  addHosts(fs.readFileSync(path.join(__dirname, 'resources', 'blocklist.txt'), 'utf8'));
  try { cosmetic = fs.readFileSync(path.join(__dirname, 'resources', 'cosmetic.css'), 'utf8'); } catch {}
  const cache = dataPath('hosts-cache.txt');
  if (fs.existsSync(cache)) addHosts(fs.readFileSync(cache, 'utf8'));
  try {
    const r = await net.fetch('https://raw.githubusercontent.com/StevenBlack/hosts/master/hosts');
    if (r.ok) { const t = await r.text(); fs.writeFileSync(cache, t); addHosts(t); }
  } catch {}
}
function isBlocked(host) {
  const p = host.split('.');
  for (let i = 0; i < p.length - 1; i++) if (blocked.has(p.slice(i).join('.'))) return true;
  return false;
}

// ---------- cookies de terceiros ----------
const SLD = new Set(['co', 'com', 'org', 'net', 'gov', 'edu', 'ac']);
function site(host) {
  const p = host.split('.');
  if (p.length <= 2) return host;
  const n = SLD.has(p[p.length - 2]) && p[p.length - 1].length === 2 ? 3 : 2;
  return p.slice(-n).join('.');
}
function thirdParty(d) {
  if (d.resourceType === 'mainFrame') return false;
  const top = d.webContents && d.webContents.getURL();
  if (!top) return false;
  try { return site(new URL(d.url).hostname) !== site(new URL(top).hostname); } catch { return false; }
}

// ---------- sessoes ----------
const sesInfo = new WeakMap();
const extLoaded = new WeakSet();
const extApi = ses => ses.extensions || ses;

function getSession(ctx) {
  const part = ctx.incognito ? `kova-incog-${ctx.id}` : `persist:kova-${ctx.accountId}`;
  const ses = session.fromPartition(part);
  if (!sesInfo.has(ses)) { sesInfo.set(ses, { accountId: ctx.accountId, incognito: ctx.incognito }); setupSession(ses); }
  return ses;
}

function setupSession(ses) {
  const st = () => prof(sesInfo.get(ses).accountId).settings;
  ses.setUserAgent(app.userAgentFallback.replace(/\s(Electron|kova|Kova)\/\S+/gi, ''));
  ses.webRequest.onBeforeRequest({ urls: ['http://*/*', 'https://*/*', 'ws://*/*', 'wss://*/*'] }, (d, cb) => {
    if (st().blockAds) {
      try {
        if (isBlocked(new URL(d.url).hostname)) {
          const c = d.webContents && byWC.get(d.webContents.id);
          if (c) { c.blockedCount++; notify(c); }
          return cb({ cancel: true });
        }
      } catch {}
    }
    cb({});
  });
  ses.webRequest.onBeforeSendHeaders((d, cb) => {
    const h = d.requestHeaders, s = st();
    if (s.sendDNT) { h['Sec-GPC'] = '1'; h['DNT'] = '1'; }
    if (s.blockThirdPartyCookies && thirdParty(d)) delete h['Cookie'];
    cb({ requestHeaders: h });
  });
  ses.webRequest.onHeadersReceived((d, cb) => {
    const h = d.responseHeaders || {};
    if (st().blockThirdPartyCookies && thirdParty(d))
      for (const k of Object.keys(h)) if (k.toLowerCase() === 'set-cookie') delete h[k];
    cb({ responseHeaders: h });
  });
  ses.setPermissionRequestHandler((_wc, perm, cb) => cb(perm === 'fullscreen' || perm === 'clipboard-sanitized-write'));
  ses.on('will-download', (_e, item) => {
    const dir = app.getPath('downloads');
    const ext = path.extname(item.getFilename()), base = path.basename(item.getFilename(), ext);
    let target = path.join(dir, item.getFilename()), n = 1;
    while (fs.existsSync(target)) target = path.join(dir, `${base} (${n++})${ext}`);
    item.setSavePath(target);
    const rec = { id: ++dlSeq, name: path.basename(target), url: item.getURL(), total: item.getTotalBytes(), received: 0, state: 'progressing', path: target };
    downloads.unshift(rec); dlItems.set(rec.id, item);
    item.on('updated', (_ev, state) => {
      rec.received = item.getReceivedBytes(); rec.total = item.getTotalBytes();
      rec.state = state === 'interrupted' ? 'interrupted' : item.isPaused() ? 'paused' : 'progressing';
      sendAll('downloads', downloads);
    });
    item.once('done', (_ev, state) => { rec.state = state; dlItems.delete(rec.id); sendAll('downloads', downloads); });
    sendAll('downloads', downloads);
  });
}

async function loadExtensions(ctx) {
  if (ctx.incognito || extLoaded.has(ctx.ses)) return;
  extLoaded.add(ctx.ses);
  const p = prof(ctx.accountId);
  for (const e of p.exts) {
    if (e.enabled === false) continue;
    try {
      const x = await extApi(ctx.ses).loadExtension(e.path, { allowFileAccess: true });
      e.id = x.id; e.name = x.name; e.version = x.version; e.error = null;
    } catch (err) { e.error = String(err.message || err); }
  }
  saveP(p, 'exts');
}

async function installExtension(ctx) {
  const r = await dialog.showOpenDialog(ctx.win, {
    title: 'Instalar extensão', properties: ['openFile', 'openDirectory'],
    filters: [{ name: 'Extensão (.crx, .zip) ou pasta', extensions: ['crx', 'zip'] }],
  });
  if (r.canceled || !r.filePaths[0]) return { cancelled: true };
  const p = prof(ctx.accountId);
  let src = r.filePaths[0];
  try {
    if (fs.statSync(src).isFile()) {
      const buf = fs.readFileSync(src);
      let zip = buf;
      if (buf.slice(0, 4).toString() === 'Cr24') {
        zip = buf.readUInt32LE(4) === 2
          ? buf.slice(16 + buf.readUInt32LE(8) + buf.readUInt32LE(12))
          : buf.slice(12 + buf.readUInt32LE(8));
      }
      const dest = path.join(p.dir, 'extensions', String(Date.now()));
      fs.mkdirSync(dest, { recursive: true });
      new (require('adm-zip'))(zip).extractAllTo(dest, true);
      src = dest;
    }
    if (!fs.existsSync(path.join(src, 'manifest.json'))) return { error: 'manifest.json não encontrado' };
    const x = await extApi(ctx.ses).loadExtension(src, { allowFileAccess: true });
    p.exts.push({ path: src, id: x.id, name: x.name, version: x.version, enabled: true });
    saveP(p, 'exts');
    return { ok: true };
  } catch (err) { return { error: String(err.message || err) }; }
}

// ---------- utilitarios de janela ----------
const active = ctx => ctx.tabs.find(t => t.id === ctx.activeId);
const wcOf = ctx => { const t = active(ctx); return t && t.view.webContents; };

function internalWCs(ctx) {
  const out = [];
  if (ctx.win && !ctx.win.isDestroyed()) out.push(ctx.win.webContents);
  if (ctx.overlay) out.push(ctx.overlay.webContents);
  for (const t of ctx.tabs) {
    const wc = t.view.webContents;
    if (!wc.isDestroyed() && wc.getURL().startsWith(UI_URL + '/')) out.push(wc);
  }
  return out;
}
function broadcast(ctx, ch, d) { for (const w of internalWCs(ctx)) if (!w.isDestroyed()) w.send(ch, d); }
function sendAll(ch, d, accountId) { for (const c of ctxs) if (!accountId || c.accountId === accountId) broadcast(c, ch, d); }

function toURL(ctx, input) {
  input = (input || '').trim();
  if (!input) return NEWTAB;
  const k = input.match(/^kova:\/\/([a-z]+)/i);
  if (k) return INTERNAL[k[1].toLowerCase()] || NEWTAB;
  if (/^(https?:\/\/|view-source:https?:)/i.test(input)) return input;
  if (/^(localhost|\d{1,3}(\.\d{1,3}){3})(:\d+)?(\/|$)/.test(input)) return 'http://' + input;
  if (/^[^\s/]+\.[a-z]{2,}(:\d+)?(\/\S*)?$/i.test(input)) return 'https://' + input;
  return (ENGINES[prof(ctx.accountId).settings.searchEngine] || ENGINES.duckduckgo) + encodeURIComponent(input);
}
function displayUrl(url) {
  if (url.startsWith(UI_URL + '/')) {
    const [f, h] = url.slice(UI_URL.length + 1).split('#');
    const n = f.replace('.html', '');
    return n === 'newtab' ? '' : 'kova://' + (n === 'settings' && h ? h : n);
  }
  return url;
}

function layout(ctx) {
  if (!ctx.win || ctx.win.isDestroyed()) return;
  const [w, h] = ctx.win.getContentSize();
  const ch = ctx.fs ? 0 : CHROME_H;
  for (const t of ctx.tabs) t.view.setBounds({ x: 0, y: ch, width: w, height: Math.max(0, h - ch) });
  if (ctx.overlay) ctx.overlay.setBounds({ x: 0, y: 0, width: w, height: h });
}

function state(ctx) {
  const t = active(ctx), wc = t && t.view.webContents;
  const raw = wc ? wc.getURL() : '';
  const p = prof(ctx.accountId), a = accounts.find(x => x.id === ctx.accountId) || accounts[0];
  return {
    tabs: ctx.tabs.map(x => ({
      id: x.id, title: x.view.webContents.getTitle() || 'Nova aba', loading: x.view.webContents.isLoading(),
      favicon: x.favicon, pinned: x.pinned, groupId: x.groupId, muted: x.view.webContents.isAudioMuted(),
      audible: x.view.webContents.isCurrentlyAudible(),
    })),
    groups: ctx.groups, activeId: ctx.activeId, url: displayUrl(raw), rawUrl: raw,
    loading: wc ? wc.isLoading() : false,
    canGoBack: wc ? wc.navigationHistory.canGoBack() : false,
    canGoForward: wc ? wc.navigationHistory.canGoForward() : false,
    blockedCount: ctx.blockedCount, bookmarked: p.bookmarks.some(b => b.url === raw),
    incognito: ctx.incognito, account: a, zoom: wc ? wc.getZoomLevel() : 0,
    engine: ENGINE_NAMES[p.settings.searchEngine],
  };
}
const timers = new Map();
function notify(ctx) {
  clearTimeout(timers.get(ctx));
  timers.set(ctx, setTimeout(() => { if (ctx.win && !ctx.win.isDestroyed()) ctx.win.webContents.send('state', state(ctx)); }, 40));
}

// ---------- historico ----------
function addHistory(ctx, url, title) {
  if (ctx.incognito || !/^https?:/i.test(url)) return;
  const p = prof(ctx.accountId);
  if (p.history[0] && p.history[0].url === url && Date.now() - p.history[0].ts < 3000) return;
  p.history.unshift({ url, title: title || url, ts: Date.now() });
  if (p.history.length > 3000) p.history.length = 3000;
  saveHistLater(p);
}
function updateHistoryTitle(ctx, url, title) {
  if (ctx.incognito) return;
  const p = prof(ctx.accountId), h = p.history.find(x => x.url === url);
  if (h && title) { h.title = title; saveHistLater(p); }
}

// ---------- abas ----------
function createTab(ctx, url, opts = {}) {
  const view = new WebContentsView({
    webPreferences: { preload: path.join(__dirname, 'preload.js'), contextIsolation: true, sandbox: true, session: ctx.ses },
  });
  const wc = view.webContents, id = ctx.nextId++;
  const tab = { id, view, groupId: null, pinned: false, favicon: null };
  ctx.tabs.push(tab);
  byWC.set(wc.id, ctx);
  ctx.win.contentView.addChildView(view);
  if (ctx.overlay && ctx.overlayName) ctx.win.contentView.addChildView(ctx.overlay);
  wc.setWebRTCIPHandlingPolicy('default_public_interface_only');
  wc.setWindowOpenHandler(({ url: u }) => { if (/^https?:/i.test(u)) createTab(ctx, u); return { action: 'deny' }; });
  wc.on('will-navigate', (e, u) => { if (u.startsWith('file:') && !u.startsWith(UI_URL)) e.preventDefault(); });
  ['did-navigate-in-page', 'page-title-updated', 'did-start-loading', 'did-stop-loading', 'audio-state-changed']
    .forEach(ev => wc.on(ev, () => notify(ctx)));
  wc.on('did-navigate', (_e, u) => { addHistory(ctx, u, wc.getTitle()); tab.favicon = null; notify(ctx); });
  wc.on('page-title-updated', (_e, title) => updateHistoryTitle(ctx, wc.getURL(), title));
  wc.on('page-favicon-updated', (_e, favs) => { tab.favicon = favs[0] || null; notify(ctx); });
  wc.on('dom-ready', () => {
    if (cosmetic && prof(ctx.accountId).settings.blockAds && /^https?:/i.test(wc.getURL())) wc.insertCSS(cosmetic).catch(() => {});
  });
  wc.on('enter-html-full-screen', () => { ctx.fs = true; ctx.win.setFullScreen(true); layout(ctx); });
  wc.on('leave-html-full-screen', () => { ctx.fs = false; ctx.win.setFullScreen(false); layout(ctx); });
  wc.on('before-input-event', (e, i) => shortcuts(ctx, e, i));
  wc.on('context-menu', (_e, p) => pageMenu(ctx, wc, p));
  wc.on('destroyed', () => byWC.delete(wc.id));
  wc.loadURL(url || NEWTAB).catch(() => {});
  layout(ctx);
  if (opts.select !== false) selectTab(ctx, id);
  return id;
}

function selectTab(ctx, id) {
  if (!ctx.tabs.some(t => t.id === id)) return;
  ctx.activeId = id;
  for (const t of ctx.tabs) t.view.setVisible(t.id === id);
  active(ctx).view.webContents.focus();
  notify(ctx);
}

function closeTab(ctx, id) {
  const i = ctx.tabs.findIndex(t => t.id === id);
  if (i < 0) return;
  const [t] = ctx.tabs.splice(i, 1);
  const u = t.view.webContents.getURL();
  if (!ctx.incognito && /^https?:/i.test(u)) ctx.closedStack.push(u);
  ctx.win.contentView.removeChildView(t.view);
  t.view.webContents.close();
  if (!ctx.tabs.length) { ctx.win.close(); return; }
  if (id === ctx.activeId) selectTab(ctx, ctx.tabs[Math.min(i, ctx.tabs.length - 1)].id); else notify(ctx);
}

function moveTab(ctx, id, beforeId) {
  const i = ctx.tabs.findIndex(t => t.id === id);
  if (i < 0 || id === beforeId) return;
  const [t] = ctx.tabs.splice(i, 1);
  const j = ctx.tabs.findIndex(x => x.id === beforeId);
  ctx.tabs.splice(j < 0 ? ctx.tabs.length : j, 0, t);
  const target = ctx.tabs.find(x => x.id === beforeId);
  if (target && !t.pinned) t.groupId = target.groupId;
  ctx.groups = ctx.groups.filter(g => ctx.tabs.some(x => x.groupId === g.id));
  notify(ctx);
}

function groupTab(ctx, tabId, groupId) {
  const t = ctx.tabs.find(x => x.id === tabId);
  if (!t) return;
  if (groupId === 'new') {
    const n = ctx.groups.length + 1;
    ctx.groups.push({ id: 'g' + Date.now(), name: 'Grupo ' + n, color: GROUP_COLORS[(n - 1) % GROUP_COLORS.length], collapsed: false });
    groupId = ctx.groups[ctx.groups.length - 1].id;
  }
  t.groupId = groupId || null;
  if (groupId) { // junta a aba ao lado da ultima do grupo
    const oi = ctx.tabs.indexOf(t);
    ctx.tabs.splice(oi, 1);
    let last = -1;
    ctx.tabs.forEach((x, i) => { if (x.groupId === groupId) last = i; });
    ctx.tabs.splice(last < 0 ? oi : last + 1, 0, t);
  }
  ctx.groups = ctx.groups.filter(g => ctx.tabs.some(x => x.groupId === g.id));
  notify(ctx);
}

function tabMenu(ctx, id) {
  const t = ctx.tabs.find(x => x.id === id);
  if (!t) return;
  const wc = t.view.webContents;
  const i = ctx.tabs.indexOf(t);
  Menu.buildFromTemplate([
    { label: 'Nova aba', click: () => createTab(ctx) },
    { label: 'Recarregar', click: () => wc.reload() },
    { label: 'Duplicar', click: () => createTab(ctx, wc.getURL()) },
    { label: t.pinned ? 'Desafixar aba' : 'Fixar aba', click: () => { t.pinned = !t.pinned; if (t.pinned) { ctx.tabs.splice(ctx.tabs.indexOf(t), 1); ctx.tabs.splice(ctx.tabs.filter(x => x.pinned).length, 0, t); } notify(ctx); } },
    { label: wc.isAudioMuted() ? 'Reativar som do site' : 'Silenciar site', click: () => { wc.setAudioMuted(!wc.isAudioMuted()); notify(ctx); } },
    { type: 'separator' },
    { label: 'Adicionar a novo grupo', click: () => groupTab(ctx, id, 'new') },
    ...(ctx.groups.length ? [{ label: 'Adicionar ao grupo', submenu: ctx.groups.map(g => ({ label: g.name, click: () => groupTab(ctx, id, g.id) })) }] : []),
    ...(t.groupId ? [{ label: 'Remover do grupo', click: () => groupTab(ctx, id, null) },
      { label: 'Cor do grupo', submenu: GROUP_COLORS.map(c => ({ label: c, click: () => { const g = ctx.groups.find(x => x.id === t.groupId); if (g) { g.color = c; notify(ctx); } } })) }] : []),
    { type: 'separator' },
    { label: 'Fechar', click: () => closeTab(ctx, id) },
    { label: 'Fechar outras abas', click: () => ctx.tabs.filter(x => x.id !== id && !x.pinned).forEach(x => closeTab(ctx, x.id)) },
    { label: 'Fechar abas à direita', click: () => ctx.tabs.slice(i + 1).forEach(x => closeTab(ctx, x.id)) },
  ]).popup({ window: ctx.win });
}

function pageMenu(ctx, wc, p) {
  const engine = ENGINES[prof(ctx.accountId).settings.searchEngine];
  Menu.buildFromTemplate([
    { label: 'Voltar', enabled: wc.navigationHistory.canGoBack(), click: () => wc.navigationHistory.goBack() },
    { label: 'Avançar', enabled: wc.navigationHistory.canGoForward(), click: () => wc.navigationHistory.goForward() },
    { label: 'Recarregar', click: () => wc.reload() },
    { type: 'separator' },
    ...(p.linkURL ? [
      { label: 'Abrir link em nova aba', click: () => createTab(ctx, p.linkURL) },
      { label: 'Abrir link em janela anônima', click: () => openWindow({ incognito: true, url: p.linkURL }) },
      { label: 'Copiar endereço do link', click: () => clipboard.writeText(p.linkURL) },
      { type: 'separator' }] : []),
    ...(p.mediaType === 'image' ? [
      { label: 'Abrir imagem em nova aba', click: () => createTab(ctx, p.srcURL) },
      { label: 'Salvar imagem como…', click: () => wc.downloadURL(p.srcURL) }, { type: 'separator' }] : []),
    ...(p.selectionText ? [
      { role: 'copy', label: 'Copiar' },
      { label: `Pesquisar "${p.selectionText.slice(0, 24)}"`, click: () => createTab(ctx, engine + encodeURIComponent(p.selectionText)) },
      { type: 'separator' }] : []),
    ...(p.isEditable ? [{ role: 'paste', label: 'Colar' }, { type: 'separator' }] : []),
    { label: 'Ver código-fonte', click: () => createTab(ctx, 'view-source:' + wc.getURL()) },
    { label: 'Inspecionar elemento', click: () => wc.inspectElement(p.x, p.y) },
  ]).popup({ window: ctx.win });
}

function shortcuts(ctx, event, input) {
  if (input.type !== 'keyDown') return;
  const ctrl = input.control || input.meta, k = input.key.toLowerCase();
  const wc = wcOf(ctx);
  if (!wc) return;
  const zoom = d => wc.setZoomLevel(d === 0 ? 0 : Math.max(-4, Math.min(5, wc.getZoomLevel() + d)));
  if (input.key === 'F12' || (ctrl && input.shift && k === 'i')) { wc.isDevToolsOpened() ? wc.closeDevTools() : wc.openDevTools({ mode: 'detach' }); }
  else if (ctrl && input.shift && k === 'n') openWindow({ incognito: true, accountId: ctx.accountId });
  else if (ctrl && input.shift && k === 't') { const u = ctx.closedStack.pop(); if (u) createTab(ctx, u); }
  else if (ctrl && k === 'n') openWindow({ accountId: ctx.accountId });
  else if (ctrl && k === 't') createTab(ctx);
  else if (ctrl && k === 'w') closeTab(ctx, ctx.activeId);
  else if (ctrl && k === 'l') { ctx.win.webContents.focus(); ctx.win.webContents.send('focus-omnibox'); }
  else if (ctrl && k === 'h') createTab(ctx, INTERNAL.history);
  else if (ctrl && k === 'j') createTab(ctx, INTERNAL.downloads);
  else if (ctrl && k === 'd') runCmd(ctx, 'bookmarks:toggle');
  else if (ctrl && k === 'p') wc.print();
  else if ((ctrl && k === 'r') || input.key === 'F5') wc.reload();
  else if (input.key === 'F11') ctx.win.setFullScreen(!ctx.win.isFullScreen());
  else if (ctrl && (k === '=' || k === '+')) zoom(0.5);
  else if (ctrl && k === '-') zoom(-0.5);
  else if (ctrl && k === '0') zoom(0);
  else if (input.alt && input.key === 'ArrowLeft') wc.navigationHistory.goBack();
  else if (input.alt && input.key === 'ArrowRight') wc.navigationHistory.goForward();
  else if (ctrl && /^[1-9]$/.test(k)) { const t = k === '9' ? ctx.tabs[ctx.tabs.length - 1] : ctx.tabs[+k - 1]; if (t) selectTab(ctx, t.id); }
  else if (ctrl && k === 'tab') {
    const i = ctx.tabs.findIndex(t => t.id === ctx.activeId);
    selectTab(ctx, ctx.tabs[(i + (input.shift ? ctx.tabs.length - 1 : 1)) % ctx.tabs.length].id);
  } else if (input.key === 'Escape' && ctx.overlayName) hideOverlay(ctx);
  else return;
  event.preventDefault();
}

// ---------- overlay (menu, contas, extensoes) ----------
function showOverlay(ctx, name) {
  if (!ctx.overlay) {
    ctx.overlay = new WebContentsView({ webPreferences: { preload: path.join(__dirname, 'preload.js'), contextIsolation: true, sandbox: true } });
    ctx.overlay.setBackgroundColor('#00000000');
    const wc = ctx.overlay.webContents;
    byWC.set(wc.id, ctx);
    wc.on('before-input-event', (e, i) => { if (i.type === 'keyDown' && i.key === 'Escape') { hideOverlay(ctx); e.preventDefault(); } });
    wc.once('did-finish-load', () => { ctx.overlayReady = true; if (ctx.overlayName) wc.send('overlay', { name: ctx.overlayName }); });
    wc.loadURL(ui('overlay.html'));
  }
  ctx.overlayName = name;
  ctx.win.contentView.addChildView(ctx.overlay);
  layout(ctx);
  if (ctx.overlayReady) ctx.overlay.webContents.send('overlay', { name });
  ctx.overlay.webContents.focus();
}
function hideOverlay(ctx) {
  if (!ctx.overlay || !ctx.overlayName) return;
  ctx.overlayName = null;
  ctx.overlay.webContents.send('overlay', { name: null });
  ctx.win.contentView.removeChildView(ctx.overlay);
  const wc = wcOf(ctx); if (wc) wc.focus();
}

// ---------- IPC ----------
async function runCmd(ctx, cmd, arg) {
  const wc = wcOf(ctx), p = prof(ctx.accountId);
  switch (cmd) {
    case 'state': return state(ctx);
    case 'newTab': return createTab(ctx, arg ? toURL(ctx, arg) : undefined);
    case 'closeTab': return closeTab(ctx, arg);
    case 'selectTab': return selectTab(ctx, arg);
    case 'moveTab': return moveTab(ctx, arg.id, arg.before);
    case 'tab:menu': return tabMenu(ctx, arg);
    case 'group:toggle': { const g = ctx.groups.find(x => x.id === arg); if (g) { g.collapsed = !g.collapsed; notify(ctx); } return; }
    case 'go': return wc && wc.loadURL(toURL(ctx, arg)).catch(() => {});
    case 'home': return wc && wc.loadURL(NEWTAB);
    case 'back': return wc && wc.navigationHistory.goBack();
    case 'forward': return wc && wc.navigationHistory.goForward();
    case 'reload': return wc && (wc.isLoading() ? wc.stop() : wc.reload());
    case 'newWindow': return openWindow({ accountId: ctx.accountId });
    case 'newIncognito': return openWindow({ incognito: true, accountId: ctx.accountId });
    case 'overlay:show': return showOverlay(ctx, arg);
    case 'overlay:close': return hideOverlay(ctx);
    case 'zoom': return wc && wc.setZoomLevel(arg === 0 ? 0 : Math.max(-4, Math.min(5, wc.getZoomLevel() + arg)));
    case 'print': return wc && wc.print();
    case 'devtools': return wc && (wc.isDevToolsOpened() ? wc.closeDevTools() : wc.openDevTools({ mode: 'detach' }));
    case 'fullscreen': return ctx.win.setFullScreen(!ctx.win.isFullScreen());
    case 'quit': return app.quit();
    case 'info': return { version: app.getVersion(), electron: process.versions.electron, chromium: process.versions.chrome, platform: process.platform };

    case 'suggest:open': { // captura a pagina para mostrar as sugestoes por cima, estilo Chrome
      let img = '';
      try { img = wc ? (await wc.capturePage()).resize({ width: 960 }).toDataURL() : ''; } catch {}
      for (const t of ctx.tabs) t.view.setVisible(false);
      return img;
    }
    case 'suggest:close': { for (const t of ctx.tabs) t.view.setVisible(t.id === ctx.activeId); return; }
    case 'suggest:query': {
      const q = String(arg || '').toLowerCase().trim();
      if (!q) return p.history.slice(0, 6).map(h => ({ url: h.url, title: h.title, kind: 'history' }));
      const out = [], seen = new Set();
      for (const b of p.bookmarks) if ((b.url + ' ' + b.title).toLowerCase().includes(q) && !seen.has(b.url)) { seen.add(b.url); out.push({ url: b.url, title: b.title, kind: 'bookmark' }); }
      for (const h of p.history) { if (out.length >= 6) break; if ((h.url + ' ' + h.title).toLowerCase().includes(q) && !seen.has(h.url)) { seen.add(h.url); out.push({ url: h.url, title: h.title, kind: 'history' }); } }
      return out.slice(0, 6);
    }

    case 'settings:get': return p.settings;
    case 'settings:set':
      for (const k of Object.keys(DEFAULTS)) if (k in (arg || {})) p.settings[k] = arg[k];
      saveP(p, 'settings');
      nativeTheme.themeSource = p.settings.theme === 'amoled' ? 'dark' : p.settings.theme;
      sendAll('settings', p.settings, ctx.accountId); return p.settings;

    case 'bookmarks:get': return p.bookmarks;
    case 'bookmarks:toggle': {
      if (!wc) return;
      const u = wc.getURL();
      if (!/^https?:/i.test(u)) return;
      p.bookmarks = p.bookmarks.some(b => b.url === u) ? p.bookmarks.filter(b => b.url !== u) : [...p.bookmarks, { url: u, title: wc.getTitle() || u }];
      saveP(p, 'bookmarks'); notify(ctx); return;
    }
    case 'bookmarks:remove': p.bookmarks = p.bookmarks.filter(b => b.url !== arg); saveP(p, 'bookmarks'); notify(ctx); return;

    case 'history:get': {
      const q = String(arg || '').toLowerCase();
      return p.history.filter(h => !q || (h.url + ' ' + h.title).toLowerCase().includes(q)).slice(0, 500);
    }
    case 'history:remove': p.history = p.history.filter(h => h.ts !== arg); saveP(p, 'history'); return;
    case 'history:clear': p.history = []; saveP(p, 'history'); return;

    case 'cookies:list': {
      const by = {};
      for (const c of await ctx.ses.cookies.get({})) { const d = c.domain.replace(/^\./, ''); (by[d] = by[d] || []).push(c.name); }
      return Object.entries(by).map(([domain, names]) => ({ domain, count: names.length, names: names.slice(0, 8) })).sort((a, b) => b.count - a.count);
    }
    case 'cookies:remove': {
      for (const c of await ctx.ses.cookies.get({})) if (c.domain.replace(/^\./, '') === arg)
        await ctx.ses.cookies.remove(`${c.secure ? 'https' : 'http'}://${c.domain.replace(/^\./, '')}${c.path}`, c.name);
      return;
    }
    case 'cookies:export': { // formato Netscape (cookies.txt): yt-dlp, mpv, curl, wget...
      const cookies = await ctx.ses.cookies.get({});
      const lines = ['# Netscape HTTP Cookie File', ...cookies.map(c => [
        (c.httpOnly ? '#HttpOnly_' : '') + c.domain, c.domain.startsWith('.') ? 'TRUE' : 'FALSE', c.path,
        c.secure ? 'TRUE' : 'FALSE', Math.floor(c.expirationDate || 0), c.name, c.value].join('\t'))];
      const { filePath } = await dialog.showSaveDialog(ctx.win, { defaultPath: 'kova-cookies.txt' });
      if (filePath) fs.writeFileSync(filePath, lines.join('\n') + '\n');
      return;
    }
    case 'data:clear': {
      const o = arg || { history: true, cookies: true, cache: true };
      if (o.history) { p.history = []; saveP(p, 'history'); }
      if (o.cookies) await ctx.ses.clearStorageData();
      if (o.cache) await ctx.ses.clearCache();
      return;
    }

    case 'accounts:get': return { list: accounts, current: ctx.accountId };
    case 'accounts:add': {
      const id = 'a' + Date.now();
      accounts.push({ id, name: String(arg.name || 'Conta').slice(0, 24), color: arg.color || GROUP_COLORS[accounts.length % 6] });
      saveAccounts(); return id;
    }
    case 'accounts:remove': {
      if (arg === 'default') return;
      for (const c of [...ctxs]) if (c.accountId === arg) c.win.close();
      accounts = accounts.filter(a => a.id !== arg);
      try { await session.fromPartition('persist:kova-' + arg).clearStorageData(); } catch {}
      fs.rmSync(dataPath('profiles', arg), { recursive: true, force: true });
      profiles.delete(arg); if (lastAccount === arg) lastAccount = 'default';
      saveAccounts(); return;
    }
    case 'account:open': lastAccount = arg; saveAccounts(); openWindow({ accountId: arg }); return;
    case 'profile:export': {
      const { filePath } = await dialog.showSaveDialog(ctx.win, { defaultPath: 'kova-perfil.json' });
      if (filePath) fs.writeFileSync(filePath, JSON.stringify({ kova: 1, bookmarks: p.bookmarks, settings: p.settings }, null, 2));
      return;
    }
    case 'profile:import': {
      const r = await dialog.showOpenDialog(ctx.win, { properties: ['openFile'], filters: [{ name: 'Perfil Kova', extensions: ['json'] }] });
      if (r.canceled) return;
      const j = rd(r.filePaths[0], null);
      if (!j || j.kova !== 1) return { error: 'Arquivo inválido' };
      for (const b of j.bookmarks || []) if (b.url && !p.bookmarks.some(x => x.url === b.url)) p.bookmarks.push({ url: b.url, title: b.title || b.url });
      for (const k of Object.keys(DEFAULTS)) if (j.settings && k in j.settings) p.settings[k] = j.settings[k];
      saveP(p, 'bookmarks'); saveP(p, 'settings'); sendAll('settings', p.settings, ctx.accountId); notify(ctx);
      return { ok: true };
    }

    case 'ext:list': return p.exts;
    case 'ext:install': return installExtension(ctx);
    case 'ext:toggle': {
      const e = p.exts.find(x => x.path === arg);
      if (!e) return;
      e.enabled = e.enabled === false;
      if (e.enabled) { try { const x = await extApi(ctx.ses).loadExtension(e.path, { allowFileAccess: true }); e.id = x.id; e.error = null; } catch (err) { e.error = String(err.message || err); } }
      else if (e.id) { try { extApi(ctx.ses).removeExtension(e.id); } catch {} }
      saveP(p, 'exts'); return p.exts;
    }
    case 'ext:remove': {
      const e = p.exts.find(x => x.path === arg);
      if (e && e.id) { try { extApi(ctx.ses).removeExtension(e.id); } catch {} }
      p.exts = p.exts.filter(x => x.path !== arg); saveP(p, 'exts'); return p.exts;
    }

    case 'downloads:get': return downloads;
    case 'downloads:open': { const d = downloads.find(x => x.id === arg); if (d) shell.openPath(d.path); return; }
    case 'downloads:show': { const d = downloads.find(x => x.id === arg); if (d) shell.showItemInFolder(d.path); return; }
    case 'downloads:cancel': { const it = dlItems.get(arg); if (it) it.cancel(); return; }
    case 'downloads:clear': downloads.splice(0, downloads.length, ...downloads.filter(d => d.state === 'progressing')); sendAll('downloads', downloads); return;
  }
}

ipcMain.handle('kova', async (e, cmd, arg) => {
  const ctx = byWC.get(e.sender.id);
  if (!ctx || !e.senderFrame || !e.senderFrame.url.startsWith(UI_URL + '/')) return null;
  try { return await runCmd(ctx, cmd, arg); } catch (err) { return { error: String(err.message || err) }; }
});

// ---------- janelas ----------
function openWindow(o = {}) {
  const accountId = o.accountId || lastAccount, incognito = !!o.incognito;
  const ctx = { id: ++ctxSeq, accountId, incognito, tabs: [], activeId: null, nextId: 1, groups: [], closedStack: [], blockedCount: 0, fs: false };
  ctxs.add(ctx); lastCtx = ctx;
  ctx.ses = getSession(ctx);
  ctx.win = new BrowserWindow({
    width: 1280, height: 820, minWidth: 640, minHeight: 420, title: incognito ? 'Kova (Anônima)' : 'Kova', icon: ICON,
    autoHideMenuBar: true, backgroundColor: incognito ? '#1b1626' : '#0f0d16',
    webPreferences: { preload: path.join(__dirname, 'preload.js'), contextIsolation: true, sandbox: true },
  });
  byWC.set(ctx.win.webContents.id, ctx);
  ctx.win.webContents.setWindowOpenHandler(() => ({ action: 'deny' }));
  ctx.win.webContents.on('before-input-event', (e, i) => shortcuts(ctx, e, i));
  ctx.win.on('resize', () => layout(ctx));
  ctx.win.on('focus', () => { lastCtx = ctx; });
  ctx.win.on('closed', () => {
    ctxs.delete(ctx); byWC.forEach((c, id) => { if (c === ctx) byWC.delete(id); });
    if (incognito) ctx.ses.clearStorageData().catch(() => {});
    if (lastCtx === ctx) lastCtx = [...ctxs].pop() || null;
  });
  ctx.win.loadFile(path.join(UI, 'index.html'));
  loadExtensions(ctx).finally(() => { if (!ctx.win.isDestroyed()) createTab(ctx, o.url ? toURL(ctx, o.url) : undefined); });
  return ctx;
}

// ---------- inicio ----------
if (!app.requestSingleInstanceLock()) app.quit();
else {
  app.whenReady().then(() => {
    const acc = rd(dataPath('accounts.json'), null);
    accounts = (acc && acc.list && acc.list.length) ? acc.list : [{ id: 'default', name: 'Local', color: '#7c5cff' }];
    lastAccount = acc && accounts.some(a => a.id === acc.last) ? acc.last : 'default';
    const th = prof(lastAccount).settings.theme;
    nativeTheme.themeSource = th === 'amoled' ? 'dark' : th;
    if (process.platform !== 'darwin') Menu.setApplicationMenu(null);
    loadBlocklist();
    const arg = process.argv.slice(1).find(a => /^https?:\/\//i.test(a));
    openWindow({ url: arg });
  });
  app.on('second-instance', (_e, argv) => {
    const arg = argv.slice(1).find(a => /^https?:\/\//i.test(a));
    const c = lastCtx;
    if (!c || c.win.isDestroyed()) return openWindow({ url: arg });
    if (c.win.isMinimized()) c.win.restore();
    c.win.focus();
    if (arg) createTab(c, arg);
  });
  app.on('window-all-closed', () => app.quit());
}
