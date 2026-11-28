const $ = s => document.querySelector(s);
$('#f').onsubmit = e => { e.preventDefault(); kova.call('go', $('#q').value); };
const DEFAULT = [['YouTube', 'https://www.youtube.com'], ['Wikipedia', 'https://pt.wikipedia.org'], ['GitHub', 'https://github.com'], ['Reddit', 'https://www.reddit.com']];
(async () => {
  const marks = (await kova.call('bookmarks:get')) || [];
  const list = marks.length ? marks.slice(0, 8).map(b => [b.title || b.url, b.url]) : DEFAULT;
  list.forEach(([title, url], i) => {
    let host = ''; try { host = new URL(url).hostname; } catch { return; }
    const a = document.createElement('a'); a.className = 'tile'; a.href = '#'; a.style.animationDelay = (0.25 + i * 0.06) + 's';
    const ic = document.createElement('i'); ic.textContent = host.replace('www.', '')[0].toUpperCase();
    ic.style.background = `hsl(${[...host].reduce((h, c) => h + c.charCodeAt(0), 0) % 360} 55% 38%)`;
    const t = document.createElement('span'); t.textContent = title.length > 16 ? host.replace('www.', '') : title;
    a.append(ic, t); a.onclick = e => { e.preventDefault(); kova.call('go', url); };
    $('#tiles').append(a);
  });
  const s = await kova.call('state');
  $('#stat').textContent = s.incognito ? 'Você está em uma janela anônima. O Kova não salva histórico nem cookies.' : `🛡 ${s.blockedCount} rastreadores bloqueados nesta janela`;
})();
