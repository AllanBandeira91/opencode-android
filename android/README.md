# OpenCode Infinite — Android

Este APK roda o **servidor OpenCode de verdade** dentro do celular
(foreground service, loopback + senha aleatória por start só em
memória) e abre **direto** a **interface completa**
do OpenCode Infinite (`opencode_desktop` via host `dev.rune`,
narrow): abrir o app mostra uma splash mínima, o servidor sobe
sozinho (~1s) e a UI entra sem tela de opções. Se o servidor falhar,
uma tela de erro simples oferece tentar de novo, compartilhar
diagnóstico (redigido) e alternar o backend GPU. Modelo de
confiança e limitações: `../SECURITY.md` e `../README-ANDROID.md`.

## O que já foi validado em aparelho físico Android (2026-12-18)

- Exec de binários em `jniLibs`/`nativeLibraryDir`, symlink
  `filesDir/bin`, foreground service vivo por ~7 min com tela
  apagada, shell Rune desenha e responde a toque
- Servidor local real no aparelho: boot ~0,7s, `GET /openapi.json`
  autenticado **HTTP 200**, migrations do `bun:sqlite` no aparelho
- UI completa abre (diag4, após corrigir o esgotamento de TLS
  keys com TLS emulado) e build release (perf1) p/ fluidez, com
  FPS/frame-time em `perf-frame.log`

## Teste deste APK — v23 `0.1.1-android`

APK **universal único**: `arm64-v8a` + `armeabi-v7a` no mesmo
arquivo (o Android escolhe as libs do aparelho na instalação).
Sidecar por ABI: Bun compilado no arm64; no armv7, o mesmo servidor
em bundle JS rodando em Node.js 24 (Bun não tem target Android
arm32). UI Rust/Rune release nas duas, GLES padrão. Daqui em diante
só se gera o universal (`./build-apk.sh` sem `ABI=`).

Package padrão: **`com.opencode.infinite`** (ícone e splash com a
logo do OpenCode, do asset upstream
`packages/desktop/icons/prod/icon.png` /
`packages/app/public/favicon-v3.svg`).

> ⚠️ **Instalação nova:** a troca de package faz o Android tratar
> este APK como um app diferente do anterior — o perfil/login do
> app antigo **não migra** (sem exportação segura nesta rodada;
> backup continua fechado de propósito). Faça login de novo neste,
> valide, e só depois desinstale o antigo. Não rode os dois ao
> mesmo tempo.

1. Instale `out/opencode-infinite-0.1.1-universal.apk` — ele
   coexiste com o app antigo até você desinstalá-lo. Num aparelho
   32 bits (armeabi-v7a), o primeiro boot demora mais (extração do
   bundle Node + cache do V8); os seguintes são mais rápidos.
2. Abra o app: splash só com a logo, depois cai **direto na
   interface** sem tocar em nada. Permita notificações se pedir.
3. Faça login se pedir e tente uma conversa com um **modelo
   free**. Confira que nenhum conteúdo interativo fica sob a barra
   de status (topo) nem sob a barra de navegação/gestos (base).
4. Abra o seletor de modelos: toque no cabeçalho **OpenCode
   Free** (linha inteira) para colapsar/expandir o grupo e role a
   lista de modelos até o fim — **Gerenciar modelos** tem que
   ficar visível acima da barra de gestos.
5. Abra o menu **Arquivo**: não pode haver rótulos CTRL/SHIFT
   (atalhos de PC ocultos no Android; com teclado físico eles
   continuam funcionando).
6. Copie um texto de outro app, segure (long-press) no campo de
   escrita e toque **Colar**; copie uma imagem, segure e cole —
   ela tem que virar anexo. Selecione texto digitado e confira
   Copiar/Recortar.
7. Toque no composer: o teclado abre e a barra Infinite (Auto,
   None, Advanced, Status, Change IP, Auto-rotate, Auto JB,
   Settings e a linha de status) some, com o composer logo acima
   do teclado; feche o teclado e a barra volta.
8. Aperte **voltar** (sai do app; o servidor segue na
   notificação) e reabra: deve entrar direto de novo.
9. Se cair na tela de erro, toque em **Compartilhar diagnóstico**
   nela e mande o arquivo aqui.

## Build

`./build-apk.sh` (sem Gradle): compila o probe C, reaproveita o sidecar
de `../phase4/out/libopencode-cli.so` (rebuild só se faltar ou com
`REBUILD_SIDECAR=1`, via `phase4/build-sidecar.ts`), reaproveita a UI
completa de `../phase4/ui-shell/out/libopencode_shell.so` (rebuild se
faltar, se as fontes do ui-shell mudarem ou com `REBUILD_UI_SHELL=1` —
use também após mudanças no repo), compila o host Kotlin `dev.rune`
vendorizado e o Java, empacota com aapt2/d8 e assina com chave debug
local em `out/debug.keystore`.

## Layout

- `app/src/main/java/com/opencode/infinite/` — entrada direta (splash/erro),
  `SidecarService` (foreground service dona do sidecar) e `ServerState`
  (senha só em memória + `server-state.txt` sem segredo), `Diag`
  (app.log rotativo, sessão/estágio, watchdog, diagnóstico
  compartilhável redigido) e `DiagProvider`. Backend GPU padrão GLES
  (`gpu-backend.txt`, ciclo só na tela de erro; env
  `RUNE_GPU_BACKEND` injetado antes da UI). Abrir a UI
  injeta `OPENCODE_SERVER_URL`/`OPENCODE_SERVER_PASSWORD` via
  `Os.setenv` da memória do serviço; a senha nunca vai p/ disco/log e
  não é herdada pelo sidecar nem pelas ferramentas que ele spawna.
- `app/src/main/java/dev/rune/` — host Android do Rune (vendorizado da rev
  pinada, MIT; `LICENSE-rune-host.txt`); manifest declara
  `RuneClipboardProvider` (`<package>.rune.clipboard`)
- `app/src/main/jni/hello.c`, `app/src/main/bun/` — probes antigos
  (Fases 2/3), aposentados e fora do APK desde a v22
- `app/src/main/res/` — ícone adaptativo + mipmaps e logo da splash
  (asset upstream do OpenCode), `xml/` com network security config (cleartext só
  loopback) e regras de backup/data-extraction (tudo excluído)
- `shell/` — crate Rust do shell de validação antigo, aposentado nesta
  entrega (a UI completa vem de `../phase4/ui-shell/`)
- Sidecar + UI completa: `../phase4/` (entrypoint só-servidor, build
  Android e `ui-shell/` com `opencode_desktop::run_native`)
