(async () => {
  const apply = s => {
    document.documentElement.dataset.theme = s.theme === 'system'
      ? (matchMedia('(prefers-color-scheme: dark)').matches ? 'dark' : 'light') : s.theme;
    document.documentElement.style.setProperty('--accent', s.accent);
    document.documentElement.dataset.anim = s.animations === false ? 'off' : 'on';
  };
  apply(await kova.call('settings:get'));
  kova.on('settings', apply);
  matchMedia('(prefers-color-scheme: dark)').addEventListener('change', async () => apply(await kova.call('settings:get')));
})();
