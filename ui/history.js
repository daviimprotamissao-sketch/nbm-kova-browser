const $ = s => document.querySelector(s);
async function load() {
  const items = (await kova.call('history:get', $('#q').value)) || [];
  const list = $('#list'); list.textContent = '';
  if (!items.length) { list.innerHTML = '<p class="muted">Nada por aqui.</p>'; return; }
  let day = '', card;
  for (const h of items) {
    const d = new Date(h.ts), label = d.toLocaleDateString('pt-BR', { weekday: 'long', day: 'numeric', month: 'long' });
    if (label !== day) { day = label; const t = document.createElement('div'); t.className = 'day'; t.textContent = label; card = document.createElement('div'); card.className = 'card'; list.append(t, card); }
    const r = document.createElement('div'); r.className = 'h';
    r.innerHTML = `<span class="tm">${d.toLocaleTimeString('pt-BR', { hour: '2-digit', minute: '2-digit' })}</span><div class="ti"><b></b><small></small></div><button title="Remover">${svg('close', 14)}</button>`;
    r.querySelector('b').textContent = h.title; r.querySelector('small').textContent = h.url;
    r.onclick = () => kova.call('go', h.url);
    r.querySelector('button').onclick = async e => { e.stopPropagation(); await kova.call('history:remove', h.ts); load(); };
    card.append(r);
  }
}
$('#q').oninput = load;
$('#clear').onclick = async () => { if (confirm('Apagar todo o histórico?')) { await kova.call('history:clear'); load(); } };
load();
