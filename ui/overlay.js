const $ = s => document.querySelector(s);
const call = (c, a) => kova.call(c, a);
const scrim = $('#scrim'), panel = $('#panel');
const close = () => call('overlay:close');
scrim.onmousedown = e => { if (e.target === scrim) close(); };
document.onkeydown = e => { if (e.key === 'Escape') close(); };

const act = (fn) => async () => { await close(); await fn(); };
function item(icon, label, key, fn) {
  const d = document.createElement('div'); d.className = 'it';
  d.innerHTML = svg(icon, 18) + '<span></span>' + (key ? `<span class="k">${key}</span>` : '');
  d.children[1].textContent = label; d.onclick = act(fn); return d;
}
const hr = () => document.createElement('hr');

async function drawMenu() {
  panel.className = ''; panel.textContent = '';
  const s = await call('state');
  panel.append(
    item('plus', 'Nova aba', 'Ctrl+T', () => call('newTab')),
    item('window', 'Nova janela', 'Ctrl+N', () => call('newWindow')),
    item('eyeoff', 'Nova janela anônima', 'Ctrl+Shift+N', () => call('newIncognito')),
    hr(),
    item('history', 'Histórico', 'Ctrl+H', () => call('newTab', 'kova://history')),
    item('download', 'Downloads', 'Ctrl+J', () => call('newTab', 'kova://downloads')),
    item('starFill', s.bookmarked ? 'Remover dos favoritos' : 'Adicionar aos favoritos', 'Ctrl+D', () => call('bookmarks:toggle')),
    item('puzzle', 'Extensões', '', () => call('newTab', 'kova://extensions')),
    hr(),
  );
  const z = document.createElement('div'); z.className = 'zoom';
  const pct = Math.round(Math.pow(1.2, s.zoom || 0) * 100);
  z.innerHTML = `<span class="l">Zoom</span><button id="zm">−</button><span style="width:44px;text-align:center">${pct}%</span><button id="zp">+</button><button id="zf" title="Tela cheia">⛶</button>`;
  panel.append(z, hr(),
    item('print', 'Imprimir…', 'Ctrl+P', () => call('print')),
    item('code', 'Ferramentas do desenvolvedor', 'F12', () => call('devtools')),
    hr(),
    item('gear', 'Configurações', '', () => call('newTab', 'kova://settings')),
    item('close', 'Sair do Kova', '', () => call('quit')),
  );
  $('#zm').onclick = async () => { await call('zoom', -0.5); drawMenu(); };
  $('#zp').onclick = async () => { await call('zoom', 0.5); drawMenu(); };
  $('#zf').onclick = act(() => call('fullscreen'));
}

async function drawAccounts() {
  panel.className = 'acc'; panel.textContent = '';
  const { list, current } = await call('accounts:get');
  const h = document.createElement('div'); h.className = 'hd'; h.textContent = 'Contas do Kova'; panel.append(h);
  for (const a of list) {
    const d = document.createElement('div'); d.className = 'it';
    d.innerHTML = `<span class="av" style="background:${a.color}">${a.name[0].toUpperCase()}</span><span></span>` + (a.id === current ? '<span class="cur">ativa</span>' : '');
    d.children[1].textContent = a.name;
    d.onclick = act(() => a.id === current ? null : call('account:open', a.id));
    panel.append(d);
  }
  panel.append(hr(), item('plus', 'Adicionar conta', '', () => call('newTab', 'kova://accounts')),
    item('gear', 'Gerenciar contas', '', () => call('newTab', 'kova://accounts')));
}

async function drawExts() {
  panel.className = 'ext'; panel.textContent = '';
  const h = document.createElement('div'); h.className = 'hd'; h.textContent = 'Extensões'; panel.append(h);
  const exts = await call('ext:list') || [];
  if (!exts.length) { const e = document.createElement('div'); e.className = 'empty'; e.textContent = 'Nenhuma extensão instalada.'; panel.append(e); }
  for (const x of exts) {
    const d = document.createElement('div'); d.className = 'it';
    d.innerHTML = svg('puzzle', 18) + '<span></span>' + `<span class="k">${x.enabled === false ? 'desligada' : x.error ? 'erro' : 'ativa'}</span>`;
    d.children[1].textContent = x.name || 'Extensão'; panel.append(d);
  }
  panel.append(hr(), item('plus', 'Instalar extensão…', '', async () => { await call('newTab', 'kova://extensions'); }),
    item('gear', 'Gerenciar extensões', '', () => call('newTab', 'kova://extensions')));
}

kova.on('overlay', async ({ name }) => {
  if (!name) { scrim.classList.remove('on'); return; }
  scrim.classList.add('on');
  panel.style.animation = 'none'; void panel.offsetWidth; panel.style.animation = '';
  if (name === 'menu') await drawMenu(); else if (name === 'accounts') await drawAccounts(); else if (name === 'extensions') await drawExts();
});
