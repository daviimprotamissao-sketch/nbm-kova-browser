const $ = s => document.querySelector(s);
const call = (c, a) => kova.call(c, a);
const omni = $('#omni');
let st = { tabs: [], groups: [], url: '' }, seen = new Set(), dragId = null;
let sugg = [], sel = -1, suggOpen = false;

$('#newtab').innerHTML = svg('plus', 18);
$('#back').innerHTML = svg('back'); $('#fwd').innerHTML = svg('forward');
$('#home').innerHTML = svg('home'); $('#ext').innerHTML = svg('puzzle');
$('#menu').innerHTML = svg('more'); $('#star').innerHTML = svg('star', 18);

function render() {
  document.documentElement.dataset.incog = st.incognito ? 'on' : 'off';
  const list = $('#tablist'); list.textContent = '';
  const groups = Object.fromEntries((st.groups || []).map(g => [g.id, g]));
  let lastGroup = null;
  for (const t of st.tabs) {
    const g = t.groupId && groups[t.groupId];
    if (g && g.id !== lastGroup) {
      const chip = document.createElement('div');
      chip.className = 'gchip'; chip.style.background = g.color; chip.textContent = g.name;
      chip.onclick = () => call('group:toggle', g.id); list.append(chip);
    }
    lastGroup = g ? g.id : null;
    if (g && g.collapsed) continue;
    const el = document.createElement('div');
    el.className = 'tab' + (t.id === st.activeId ? ' active' : '') + (t.pinned ? ' pinned' : '') + (seen.has(t.id) ? '' : ' enter') + (g ? ' grouped' : '');
    if (g) el.style.setProperty('--g', g.color);
    el.draggable = true; el.title = t.title;
    let icon;
    if (t.loading) { icon = document.createElement('div'); icon.className = 'spin'; }
    else if (t.favicon) { icon = document.createElement('img'); icon.className = 'fav'; icon.src = t.favicon; icon.onerror = () => { icon.replaceWith(globe()); }; }
    else icon = globe();
    const label = document.createElement('span'); label.textContent = (t.audible ? '🔊 ' : t.muted ? '🔇 ' : '') + t.title;
    const x = document.createElement('b'); x.innerHTML = svg('close', 12);
    x.onclick = e => { e.stopPropagation(); call('closeTab', t.id); };
    el.onclick = () => call('selectTab', t.id);
    el.onauxclick = e => { if (e.button === 1) call('closeTab', t.id); };
    el.oncontextmenu = e => { e.preventDefault(); call('tab:menu', t.id); };
    el.ondragstart = () => { dragId = t.id; };
    el.ondragover = e => e.preventDefault();
    el.ondrop = e => { e.preventDefault(); if (dragId && dragId !== t.id) call('moveTab', { id: dragId, before: t.id }); dragId = null; };
    el.append(icon, label, x); list.append(el); seen.add(t.id);
  }
  $('#back').disabled = !st.canGoBack; $('#fwd').disabled = !st.canGoForward;
  $('#reload').innerHTML = svg(st.loading ? 'close' : 'reload');
  $('#progress').classList.toggle('on', !!st.loading);
  $('#shield').innerHTML = svg('shield', 14) + (st.blockedCount || 0);
  $('#star').innerHTML = svg(st.bookmarked ? 'starFill' : 'star', 18);
  $('#star').style.color = st.bookmarked ? 'var(--accent)' : '';
  $('#incog').innerHTML = svg('eyeoff', 14) + 'Anônima';
  const a = st.account || {};
  $('#acct').style.background = a.color || '#7c5cff'; $('#acct').textContent = (a.name || '?')[0].toUpperCase(); $('#acct').title = a.name || '';
  const https = (st.rawUrl || '').startsWith('https:'), web = /^https?:/.test(st.rawUrl || '');
  $('#lead').innerHTML = svg(web ? (https ? 'lock' : 'info') : 'search', 16);
  omni.placeholder = 'Pesquise no ' + (st.engine || 'DuckDuckGo') + ' ou digite um endereço';
  if (document.activeElement !== omni) omni.value = st.url || '';
}
function globe() { const d = document.createElement('div'); d.innerHTML = svg('globe', 16); d.style.cssText = 'color:var(--muted);flex:none'; return d; }

kova.on('state', s => { st = s; render(); });
kova.on('focus-omnibox', () => { omni.focus(); omni.select(); });
call('state').then(s => { st = s; render(); });

// ---- omnibox + sugestoes (capturamos a pagina para mostrar a lista por cima) ----
async function openSugg() {
  if (suggOpen) return; suggOpen = true;
  const img = await call('suggest:open');
  if (!suggOpen) { call('suggest:close'); return; }
  $('#sugg').style.backgroundImage = img ? `url(${img})` : ''; $('#sugg').classList.add('on');
  refreshSugg();
}
function closeSugg() { if (!suggOpen) return; suggOpen = false; $('#sugg').classList.remove('on'); call('suggest:close'); }
async function refreshSugg() {
  const q = omni.value.trim();
  const items = await call('suggest:query', q) || [];
  sugg = [];
  if (q) sugg.push({ kind: 'search', title: q, url: q });
  sugg.push(...items); sel = -1; drawSugg();
}
function drawSugg() {
  const box = $('#suggbox'); box.textContent = '';
  sugg.forEach((s, i) => {
    const r = document.createElement('div'); r.className = 'sg' + (i === sel ? ' sel' : '');
    const ic = document.createElement('span'); ic.className = 'ic'; ic.innerHTML = svg(s.kind === 'search' ? 'search' : s.kind === 'bookmark' ? 'starFill' : 'history', 18);
    const t = document.createElement('span'); t.className = 'tt'; t.textContent = s.kind === 'search' ? s.title : (s.title || s.url);
    r.append(ic, t);
    if (s.kind !== 'search') { const u = document.createElement('span'); u.className = 'u'; u.textContent = s.url.replace(/^https?:\/\/(www\.)?/, ''); r.append(u); }
    r.onmousedown = e => e.preventDefault();
    r.onclick = () => submit(s.url);
    box.append(r);
  });
  box.style.display = sugg.length ? '' : 'none';
}
function submit(v) { call('go', v); omni.blur(); }
omni.onfocus = () => { omni.value = st.rawUrl && !st.rawUrl.startsWith('file:') ? st.rawUrl : ''; omni.select(); openSugg(); };
omni.onblur = () => { closeSugg(); omni.value = st.url || ''; };
omni.oninput = () => { if (suggOpen) refreshSugg(); };
omni.onkeydown = e => {
  if (e.key === 'Enter') submit(sel >= 0 ? sugg[sel].url : omni.value);
  else if (e.key === 'Escape') omni.blur();
  else if (e.key === 'ArrowDown') { e.preventDefault(); sel = (sel + 1) % Math.max(1, sugg.length); drawSugg(); }
  else if (e.key === 'ArrowUp') { e.preventDefault(); sel = (sel - 1 + sugg.length) % Math.max(1, sugg.length); drawSugg(); }
};
$('#sugg').onmousedown = e => { if (e.target.id === 'sugg') e.preventDefault(); };

$('#back').onclick = () => call('back');
$('#fwd').onclick = () => call('forward');
$('#reload').onclick = () => call('reload');
$('#home').onclick = () => call('home');
$('#newtab').onclick = () => call('newTab');
$('#star').onclick = () => call('bookmarks:toggle');
$('#shield').onclick = () => call('newTab', 'kova://privacy');
$('#menu').onclick = () => call('overlay:show', 'menu');
$('#acct').onclick = () => call('overlay:show', 'accounts');
$('#ext').onclick = () => call('overlay:show', 'extensions');
$('#tablist').ondblclick = e => { if (e.target.id === 'tablist') call('newTab'); };
