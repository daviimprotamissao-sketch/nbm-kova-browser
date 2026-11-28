# Kova

Navegador focado em privacidade, com visual estilo Chrome/Firefox.

## Recursos (PC e Android)
- Abas, guias anônimas, janelas (PC), histórico, favoritos, downloads
- Contas locais (dados separados por conta) + exportar/importar perfil (.json, mesmo formato nos dois)
- Temas: sistema, claro, escuro, AMOLED + 5 cores de destaque
- Adblocker padrão (lista StevenBlack + filtros visuais), cookies de terceiros bloqueados
- Extensões: PC = .crx/.zip/pasta (Electron); Android = scripts de usuário (.user.js) + extras prontos
- Codecs: H.264/AAC/VP9/AV1 + HEVC e decodificação por hardware (PC); decodificadores do aparelho (Android)
- Android: **DTools** só pelo menu ⋮ (console, elementos, rede, armazenamento, Eruda, depuração USB)
- PC: F12 abre o DevTools normal; grupos de abas, abas fixas, atalhos (Ctrl+T/N/Shift+N/H/J/D…)

## Build
- PC: `npm install && npm start` / `npm run dist`
- Workflows em `.github/workflows` (tag `v*` ou "Run workflow"): APK Android + EXE/AppImage/deb/rpm/pacman
