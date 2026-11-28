const $ = s => document.querySelector(s);
const mb = n => n > 1e9 ? (n / 1e9).toFixed(2) + ' GB' : (n / 1e6).toFixed(1) + ' MB';
function draw(list) {
  const el = $('#list'); el.textContent = '';
  if (!list.length) { el.innerHTML = '<div class="d muted">Nenhum download ainda.</div>'; return; }
  for (const d of list) {
    const r = document.createElement('div'); r.className = 'd';
    const pct = d.total ? Math.round(d.received / d.total * 100) : 0;
    const status = { progressing: `${mb(d.received)} de ${d.total ? mb(d.total) : '?'}`, completed: 'Concluído · ' + mb(d.total || d.received), cancelled: 'Cancelado', interrupted: 'Interrompido', paused: 'Pausado' }[d.state] || d.state;
    r.innerHTML = `<div class="n"></div><small>${status}</small>${d.state === 'progressing' ? `<div class="pb"><i style="width:${pct}%"></i></div>` : ''}<div class="acts"></div>`;
    r.querySelector('.n').textContent = d.name;
    const acts = r.querySelector('.acts');
    const b = (t, fn) => { const x = document.createElement('button'); x.className = 'btn ghost sm'; x.textContent = t; x.onclick = fn; acts.append(x); };
    if (d.state === 'completed') { b('Abrir', () => kova.call('downloads:open', d.id)); b('Mostrar na pasta', () => kova.call('downloads:show', d.id)); }
    if (d.state === 'progressing') b('Cancelar', () => kova.call('downloads:cancel', d.id));
    el.append(r);
  }
}
kova.on('downloads', draw);
$('#clear').onclick = () => kova.call('downloads:clear');
kova.call('downloads:get').then(draw);
