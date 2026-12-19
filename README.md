<div align="center">

# Opencode Android

**O OpenCode Infinite rodando no seu celular — interface completa, nativa, em um único APK universal.**

[![Versão](https://img.shields.io/badge/vers%C3%A3o-1.2-blue)](https://github.com/AllanBandeira91/opencode-android/releases)
[![Android](https://img.shields.io/badge/Android-8.0%2B%20(API%2026%2B)-3DDC84?logo=android&logoColor=white)](#requisitos)
[![APK universal](https://img.shields.io/badge/APK-universal%2032%20%2B%2064%20bits-orange)](#requisitos)
[![Licença](https://img.shields.io/badge/licen%C3%A7a-GPLv3-lightgrey)](LICENSE)

[Baixar na página de Releases](https://github.com/AllanBandeira91/opencode-android/releases) ·
[Como compilar](#código-fonte-e-compilação) ·
[Limitações](#limitações-atuais) ·
[Créditos](#créditos)

</div>

---

O **Opencode Android** é o porte para Android do
[OpenCode Infinite](https://gitlab.com/jekooo/opencode-infinite): a
interface completa do aplicativo, nativa e desenhada na GPU (não é uma
WebView), com o agente de código funcionando direto no aparelho. Você
toca no ícone, vê a tela de carregamento com a logo do OpenCode e cai
direto na interface — sem telas de configuração de servidor e sem
precisar de um computador ligado.

> 🚫 **PROIBIDA A VENDA:** este projeto é **gratuito e open source**.
> Ninguém está autorizado a vender este APK ou o projeto. Se você pagou
> por ele, foi enganado — peça reembolso. Baixe somente do GitHub
> oficial: **github.com/AllanBandeira91/opencode-android**.

## Novidades

### 1.2

- **Central de Permissões da IA** (Configurações > Permissões da IA):
  a IA pode acessar o dispositivo — arquivos da pasta que você
  conceder, fotos, câmera, microfone, localização, notificações,
  contatos, calendário, SMS, ligações, área de transferência, abrir
  apps/links, lanterna/vibração, Bluetooth, instalar APK, sobrepor
  apps, acessibilidade (ler/tocar na tela), uso de apps e bateria sem
  restrição. Cada permissão tem seu interruptor, com **Ativar todas** /
  **Desativar todas**, e o padrão é **tudo desligado**: ligar pede a
  permissão do Android, desligar bloqueia a IA na hora.
- **Regra: a IA não pode prejudicar o dispositivo.** Apagar dados,
  desinstalar apps, formatar ou mudar configurações críticas é
  bloqueado sempre. Ações sensíveis (enviar SMS, ligar, instalar app,
  tirar foto, gravar áudio, tocar na tela, postar por você) pedem a
  sua confirmação na hora, mesmo com a permissão ligada. Tudo que a
  IA faz no aparelho fica registrado para você auditar.
- **Contas conectadas (login pela web)**: navegador dentro do app com
  sessão persistente — Google, YouTube, Instagram, LinkedIn, GitHub,
  Facebook e X. Você faz login manualmente (a senha nunca passa pela
  IA); com a permissão ligada, a IA abre páginas e lê o que a conta
  vê, e só clica/digita com a sua confirmação. Alguns serviços
  bloqueiam login em navegador embutido (o Google costuma bloquear;
  Instagram/LinkedIn podem pedir verificação) — o app avisa e a sessão
  pode ser desconectada a qualquer momento.
- **Configurações de celular**: tela de Configurações organizada
  (conta/modelos, contas conectadas, permissões da IA, notificações,
  celular, aparência, sobre/diagnóstico), sem opções de desktop
  (atalhos de teclado de PC, layout de PC, terminal de PC) no Android.
  Layout de interface de celular, **zoom com gesto de pinça** e
  explicações em linguagem de toque/gesto.
- **Login de provedor pela web** também no DeepAI e DigitalOcean
  (colar a URL de retorno quando o navegador não alcança o app), e
  retorno `opencode://` tratado pelo app.
- **Mais fluidez e APK mais leve**, sem tirar nenhum recurso.
- **Geração de imagens**: usa o provedor de imagem que você conectar
  em Configurações > Provedores (login pela web ou chave). Os modelos
  gratuitos de conversa não geram imagem; se nenhum provedor de imagem
  estiver conectado, o erro agora diz qual provedor foi tentado e onde
  conectar, em vez de uma mensagem genérica de credencial.

### 1.1

- **Enviar arquivos, imagens e câmera para a IA** pelo botão `+`.
- **Emojis** coloridos do sistema no composer e nas mensagens.
- **Ditado por voz em pt-BR** pelo reconhecedor do Android.
- **Compartilhar para o app**: texto/imagem/arquivo de outro app abre
  no campo de escrita.
- **Fluidez**: build otimizada, menos trabalho por frame (teclado,
  rolagem e streaming mais lisos) e medição de FPS no diagnóstico.
- **Recuperação do toque**: se o toque parar de responder depois de
  enviar uma mensagem, o app detecta e se recupera; o diagnóstico
  pode ser compartilhado pela notificação do app.

### 1.0

- Primeira versão pública: interface completa nativa, APK universal
  32+64 bits, Android 8+, modelos gratuitos, entrada direta com a
  logo do OpenCode e diagnóstico compartilhável sem senhas.

## Recursos

- **Interface completa** do OpenCode Infinite adaptada para toque:
  sessões, seletor de modelos com grupos que minimizam/expandem e
  rolagem por toque, menus sem atalhos de teclado de PC (os atalhos
  continuam funcionando com teclado físico).
- **Modelos gratuitos** do OpenCode direto no seletor (grupo
  *OpenCode Free*), além dos provedores que você configurar com suas
  próprias credenciais.
- **Barra Infinite** com as opções do projeto (Auto, modos de conexão,
  Change IP, auto-rotate etc.). Ela some automaticamente enquanto o
  teclado virtual está aberto e volta ao fechar.
- **Colar texto e imagem**: segure o dedo no campo de escrita para
  colar texto copiado de outro app ou uma imagem, que entra como anexo
  na conversa. Copiar/recortar texto selecionado também funciona.
- **Anexar arquivos, fotos e câmera** (1.1): pelo botão `+` do campo
  de escrita — arquivos do aparelho (PDF, texto, código etc.), fotos
  da galeria ou foto tirada na hora com o app de câmera do sistema,
  sem pedir permissão de armazenamento nem de câmera.
- **Ditado por voz** (1.1): botão de microfone no campo de escrita usa
  o reconhecedor de voz do Android em português; o texto reconhecido
  entra na mensagem para você revisar antes de enviar.
- **Compartilhar para o app** (1.1): texto, imagem ou arquivo de outro
  app pode ser compartilhado direto para o OpenCode Android e abre no
  campo de escrita.
- **Um APK só para 32 e 64 bits** (`armeabi-v7a` + `arm64-v8a`): o
  Android escolhe automaticamente as bibliotecas certas para o seu
  aparelho. Não precisa saber a arquitetura do seu celular.
- **Compatibilidade ampla**: feito para funcionar do **Android 8.0 em
  diante** em aparelhos ARM 32 e 64 bits, incluindo aparelhos novos
  com página de memória de 16 KB. Se o driver gráfico de um aparelho
  derrubar a interface na abertura, o app troca de backend gráfico
  (GLES/Vulkan) sozinho e tenta de novo; se algo falhar, ele mostra uma
  tela de erro com botão para compartilhar um diagnóstico (sem senhas)
  em vez de simplesmente fechar.
- **Entrada direta**: ícone e tela de carregamento com a logo do
  OpenCode, sem telas intermediárias.
- Respeita as barras do sistema (notificação, gestos/navegação e
  recorte da câmera) e o teclado virtual, sem conteúdo escondido atrás
  delas.

## Requisitos

| Item | Requisito |
|---|---|
| Android | **8.0 ou mais novo** (API 26+) |
| Arquitetura | ARM 32 bits (`armeabi-v7a`) ou 64 bits (`arm64-v8a`) — o mesmo APK serve para os dois |
| Espaço | Cerca de **265 MiB** para baixar o APK, mais o espaço dos dados do app |
| Internet | Para falar com os provedores de modelo que você usar |

> Aparelhos x86/x86_64 (emuladores e alguns Chromebooks) ainda não são
> suportados nesta versão.

## Instalação

1. Na página de [**Releases**](https://github.com/AllanBandeira91/opencode-android/releases)
   deste repositório, baixe `opencode-android-1.2.apk`.
2. *(Opcional, recomendado)* Confira a integridade do arquivo
   comparando o hash dele com o publicado em `SHA256SUMS.txt`, na mesma
   Release.
3. Abra o arquivo baixado no celular e confirme a instalação. Como o
   APK é distribuído fora da Play Store, o Android pode pedir permissão
   para instalar apps da fonte que você usou para baixar (navegador,
   gerenciador de arquivos etc.) — autorize apenas para essa instalação.
4. Abra o **Opencode Android**, faça login/configure seu provedor e
   comece a conversar. Os modelos gratuitos ficam no grupo
   *OpenCode Free* do seletor de modelos.

> Se você usou alguma versão anterior de teste com outro nome de
> pacote, esta versão instala como um app novo: o login não migra
> automaticamente. Depois de validar a 1.2, pode desinstalar a antiga.

## Limitações atuais

Parte do projeto desktop ainda está em desenvolvimento no Android.
Sendo honesto:

- **Terminal, git e ferramentas de arquivos** ainda não têm paridade
  completa com o desktop.
- **Modos de conexão Infinite completos** (Auto, modos nomeados,
  Change IP, auto-rotate) estão em desenvolvimento: a barra já está na
  interface, mas os túneis ainda não foram validados de ponta a ponta
  no Android.
- As **ferramentas `rune`** do agente estão temporariamente desativadas
  no Android, aguardando reativação gradual e testada.
- Leitura em voz alta (TTS), prévia de documentos e atualização
  automática dentro do app ainda não foram portados.
- Alguns serviços bloqueiam login no navegador embutido das Contas
  conectadas (o Google costuma bloquear; Instagram/LinkedIn podem
  pedir verificação).
- O APK é assinado com **chave de desenvolvimento**. Isso
  não afeta o uso, mas uma futura troca para chave de lançamento pode
  exigir desinstalar e reinstalar o app.
- Aparelhos 32 bits e com pouca memória são necessariamente mais
  lentos: espere uma primeira abertura mais demorada. Em aparelhos com
  2 GB de RAM o app pode sofrer; com 1 GB, provavelmente não é viável.

## Segurança

- O servidor interno do app escuta **somente dentro do aparelho**
  (loopback), em porta temporária, e exige uma senha forte gerada no
  próprio aparelho a cada abertura — ela nunca é salva em disco nem
  exibida. Outros apps e a rede local não conseguem acessá-lo sem essa
  senha.
- Suas credenciais de provedores ficam no armazenamento privado do
  app, sem backup em nuvem nem transferência para outro aparelho.
- Permissões de dispositivo só são pedidas quando você liga o
  interruptor correspondente na Central de Permissões da IA; com tudo
  desligado, o app usa só o básico para funcionar.
- **Importante:** como no desktop, o agente executa ferramentas com as
  permissões do app quando você aprova na interface. Ele não é isolado
  além da sandbox do Android — trate uma sessão como trataria o
  OpenCode rodando no seu computador. Detalhes em
  [`SECURITY.md`](SECURITY.md).

## Código-fonte e compilação

Este projeto é **open source**. O código-fonte completo desta versão
está no arquivo `opencode-android-1.2-source.tar.gz`, na mesma Release,
incluindo o porte Android e o projeto base com as adaptações.

Resumo para compilar (detalhes, requisitos e notas importantes em
[`README-ANDROID.md`](README-ANDROID.md)):

- Requer Android SDK (build-tools 35), NDK, JDK 17, compilador Kotlin,
  Rust com os alvos `aarch64-linux-android` e
  `armv7-linux-androideabi`, Bun e Python 3.
- O build é um script shell, sem Gradle:

  ```sh
  cd android
  ./build-apk.sh   # gera o APK universal (32 + 64 bits)
  ```

- Gere sua própria chave de assinatura para distribuir builds seus e
  nunca publique material de assinatura.

## Licença

Este projeto é distribuído sob os termos do arquivo
[`LICENSE`](LICENSE) incluído neste repositório e no pacote de
código-fonte (GNU GPL v3, herdada do projeto base). Observação: o
README do projeto base menciona MIT, o que diverge do arquivo
`LICENSE`; enquanto isso não é esclarecido pelos autores originais,
vale o que está no arquivo `LICENSE`. Componentes de terceiros
incluídos no APK (como o runtime Node.js e suas bibliotecas) mantêm
suas próprias licenças.

## Créditos

- **[Allan Bandeira](https://github.com/AllanBandeira91)** — porte para
  Android: adaptação da interface e do servidor para rodar no celular,
  APK universal 32+64 bits, compatibilidade Android 8+, ajustes de
  toque/teclado/colar e esta publicação.
- **Equipe do [OpenCode](https://opencode.ai)** — o projeto original, o
  agente e os modelos que tornam tudo isso possível.
- **Equipe do [OpenCode Infinite](https://gitlab.com/jekooo/opencode-infinite)**
  (jekooo e contribuidores) — o projeto base deste porte, incluindo a
  interface Rune e os recursos Infinite.

Obrigado também a todos os projetos open source dos quais este app
depende.
