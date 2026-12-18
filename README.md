<div align="center">

# Opencode Android

**O OpenCode Infinite rodando no seu celular — interface completa, nativa, em um único APK universal.**

[![Versão](https://img.shields.io/badge/vers%C3%A3o-1.0-blue)](https://github.com/AllanBandeira91/opencode-android/releases)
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
   deste repositório, baixe `opencode-android-1.0.apk`.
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
> automaticamente. Depois de validar a 1.0, pode desinstalar a antiga.

## Limitações atuais

Esta é a primeira versão pública do porte; parte do projeto desktop
ainda está em desenvolvimento no Android. Sendo honesto:

- **Terminal, git e ferramentas de arquivos** ainda não têm paridade
  completa com o desktop.
- **Modos de conexão Infinite completos** (Auto, modos nomeados,
  Change IP, auto-rotate) estão em desenvolvimento: a barra já está na
  interface, mas os túneis ainda não foram validados de ponta a ponta
  no Android.
- As **ferramentas `rune`** do agente estão temporariamente desativadas
  no Android, aguardando reativação gradual e testada.
- Notificações avançadas, ditado por voz, navegador embutido, prévia de
  documentos e atualização dentro do app ainda não foram portados.
- O APK da versão 1.0 é assinado com **chave de desenvolvimento**. Isso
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
- Permissões mínimas: internet, estado da rede, serviço em primeiro
  plano, notificações e biometria (para a confirmação de presença do
  agente). Nada além disso.
- **Importante:** como no desktop, o agente executa ferramentas com as
  permissões do app quando você aprova na interface. Ele não é isolado
  além da sandbox do Android — trate uma sessão como trataria o
  OpenCode rodando no seu computador. Detalhes em
  [`SECURITY.md`](SECURITY.md).

## Código-fonte e compilação

Este projeto é **open source**. O código-fonte completo desta versão
está no arquivo `opencode-android-1.0-source.tar.gz`, na mesma Release,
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
