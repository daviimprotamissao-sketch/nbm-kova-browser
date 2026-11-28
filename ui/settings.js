const $ = s => document.querySelector(s);
const call = (c, a) => kova.call(c, a);
const SECTIONS = [['accounts', 'person', 'Contas'], ['appearance', 'palette', 'Aparência'], ['privacy', 'shield', 'Privacidade'], ['extensions', 'puzzle', 'Extensões'], ['codecs', 'video', 'Vídeo e codecs'], ['about', 'info', 'Sobre']];
const COLORS = ['#7c5cff', '#2196f3', '#2e9e5b', '#ff7043', '#e91e8c', '#f5b400'];

for (const [id, ic, label] of SECTIONS) {
  const a = document.createElement('a'); a.dataset.id = id; a.innerHTML = svg(ic, 18) + `<span>${label}</span>`;
  a.onclick = () => { location.hash = id; }; $('#nav').append(a);
}
function route() {
  const id = SECTIONS.some(s => s[0] === location.hash.slice(1)) ? location.hash.slice(1) : 'accounts';
  document.querySelectorAll('section').forEach(s => s.classList.toggle('on', s.id === id));
  document.querySelectorAll('nav a').forEach(a => a.classList.toggle('on', a.dataset.id === id));
  if (id === 'cookies' || id === 'privacy') loadCookies();
}
window.onhashchange = route;

// ---- preferencias ----
let S = {};
function colorPicker(el, current, onPick) {
  el.textContent = '';
  for (const c of COLORS) {
    const b = document.createElement('button'); b.style.background = c; b.className = c === current ? 'on' : '';
    b.onclick = () => { onPick(c); el.querySelectorAll('button').forEach(x => x.classList.remove('on')); b.classList.add('on'); }; el.append(b);
  }
}
call('settings:get').then(s => {
  S = s;
  for (const k of ['theme', 'searchEngine']) $('#' + k).value = s[k];
  for (const k of ['animations', 'blockAds', 'blockThirdPartyCookies', 'sendDNT']) $('#' + k).checked = s[k] !== false;
  colorPicker($('#accent'), s.accent, c => call('settings:set', { accent: c }));
});
document.querySelectorAll('select.input,input[type=checkbox]').forEach(el => {
  el.onchange = () => call('settings:set', { [el.id]: el.type === 'checkbox' ? el.checked : el.value });
});

// ---- contas ----
let newColor = COLORS[1];
colorPicker($('#acccolors'), newColor, c => { newColor = c; });
async function loadAccounts() {
  const { list, current } = await call('accounts:get');
  const el = $('#acclist'); el.textContent = '';
  for (const a of list) {
    const r = document.createElement('div'); r.className = 'row';
    r.innerHTML = `<div class="acc"><span class="avatar" style="background:${a.color}">${a.name[0].toUpperCase()}</span><div><div class="t"></div><div class="s">${a.id === current ? 'Conta desta janela' : 'Conta local'}</div></div></div><div style="display:flex;gap:8px"></div>`;
    r.querySelector('.t').textContent = a.name;
    const box = r.lastElementChild;
    if (a.id !== current) { const o = document.createElement('button'); o.className = 'btn ghost sm'; o.textContent = 'Abrir janela'; o.onclick = () => call('account:open', a.id); box.append(o); }
    if (a.id !== 'default') { const d = document.createElement('button'); d.className = 'btn danger sm'; d.textContent = 'Remover'; d.onclick = async () => { if (confirm('Remover a conta "' + a.name + '" e todos os dados dela?')) { await call('accounts:remove', a.id); loadAccounts(); } }; box.append(d); }
    el.append(r);
  }
}
$('#accadd').onclick = async () => { const n = $('#accname').value.trim(); if (!n) return; await call('accounts:add', { name: n, color: newColor }); $('#accname').value = ''; loadAccounts(); };
$('#pexp').onclick = () => call('profile:export');
$('#pimp').onclick = () => call('profile:import');
loadAccounts();

// ---- privacidade ----
async function loadCookies() {
  const list = (await call('cookies:list')) || [];
  const el = $('#cookies'); el.textContent = '';
  if (!list.length) { el.innerHTML = '<div class="row muted">Nenhum cookie salvo.</div>'; return; }
  for (const c of list.slice(0, 60)) {
    const r = document.createElement('div'); r.className = 'row';
    r.innerHTML = '<div><div class="t"></div><div class="s"></div></div><button class="btn ghost sm">Remover</button>';
    r.querySelector('.t').textContent = c.domain; r.querySelector('.s').textContent = `${c.count} cookie(s): ${c.names.join(', ')}`;
    r.querySelector('button').onclick = async () => { await call('cookies:remove', c.domain); loadCookies(); };
    el.append(r);
  }
}
$('#clrHist').onclick = () => call('data:clear', { history: true });
$('#clrCookies').onclick = async () => { await call('data:clear', { cookies: true }); loadCookies(); };
$('#clrCache').onclick = () => call('data:clear', { cache: true });
$('#expCookies').onclick = () => call('cookies:export');

// ---- extensoes ----
async function loadExts() {
  const list = (await call('ext:list')) || [];
  const el = $('#extlist'); el.textContent = '';
  if (!list.length) { el.innerHTML = '<div class="row muted">Nenhuma extensão instalada.</div>'; return; }
  for (const x of list) {
    const r = document.createElement('div'); r.className = 'row';
    r.innerHTML = `<div class="acc">${svg('puzzle', 26)}<div><div class="t"></div><div class="s"></div></div></div><div style="display:flex;gap:10px;align-items:center"><label class="sw"><input type="checkbox"><i></i></label><button class="btn danger sm">Remover</button></div>`;
    r.querySelector('.t').textContent = (x.name || 'Extensão') + (x.version ? ' ' + x.version : '');
    r.querySelector('.s').textContent = x.error ? 'Erro: ' + x.error : x.path;
    const cb = r.querySelector('input'); cb.checked = x.enabled !== false;
    cb.onchange = async () => { await call('ext:toggle', x.path); loadExts(); };
    r.querySelector('.danger').onclick = async () => { await call('ext:remove', x.path); loadExts(); };
    el.append(r);
  }
}
$('#extadd').onclick = async () => { const r = await call('ext:install'); if (r && r.error) alert('Não foi possível instalar: ' + r.error); loadExts(); };
loadExts();

// ---- codecs ----
const CODECS = [
  ['H.264 (AVC)', 'video/mp4; codecs="avc1.42E01E"'], ['H.265 (HEVC)', 'video/mp4; codecs="hvc1.1.6.L93.B0"'],
  ['VP8', 'video/webm; codecs="vp8"'], ['VP9', 'video/webm; codecs="vp09.00.10.08"'], ['AV1', 'video/mp4; codecs="av01.0.05M.08"'],
  ['AAC', 'audio/mp4; codecs="mp4a.40.2"'], ['MP3', 'audio/mpeg'], ['Opus', 'audio/webm; codecs="opus"'], ['Vorbis', 'audio/ogg; codecs="vorbis"'],
  ['FLAC', 'audio/flac'], ['Dolby Digital (AC-3)', 'audio/mp4; codecs="ac-3"'], ['Dolby Digital Plus (E-AC-3)', 'audio/mp4; codecs="ec-3"'],
];
const v = document.createElement('video');
$('#codectbl').innerHTML = CODECS.map(([n, t]) => {
  const ok = (window.MediaSource && MediaSource.isTypeSupported(t)) || !!v.canPlayType(t);
  return `<tr><td>${n}</td><td class="${ok ? 'ok' : 'no'}" style="text-align:right">${ok ? '✓ suportado' : '✗ indisponível'}</td></tr>`;
}).join('');

// ---- sobre ----
call('info').then(i => { $('#aboutinfo').innerHTML = `<div class="t">Kova ${i.version}</div><div class="s">Chromium ${i.chromium} · Electron ${i.electron} · ${i.platform}</div>`; });
route();
