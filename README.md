# Opencode Android

**Versão 1.0** — o OpenCode Infinite rodando no seu celular Android, em um
único APK universal (32 e 64 bits).

O Opencode Android é o porte para Android do
[OpenCode Infinite](https://gitlab.com/jekooo/opencode-infinite): a
interface completa do aplicativo, nativa e desenhada na GPU (não é uma
WebView), com o agente de código funcionando direto no aparelho. Você abre
o app e cai direto na interface — sem telas de configuração de servidor,
sem precisar de um computador ligado.

## Recursos

- **Interface completa** do OpenCode Infinite adaptada para toque:
  sessões, seletor de modelos com grupos que minimizam/expandem e rolagem
  por toque, menus sem atalhos de teclado de PC (os atalhos continuam
  funcionando com teclado físico).
- **Modelos gratuitos** do OpenCode disponíveis direto no seletor
  (grupo *OpenCode Free*), além dos provedores que você configurar com
  suas próprias credenciais.
- **Barra Infinite** com as opções do projeto (Auto, modos de conexão,
  Change IP, auto-rotate etc.). Ela some automaticamente enquanto o
  teclado virtual está aberto e volta ao fechar.
- **Colar texto e imagem**: segure o dedo no campo de escrita para colar
  texto copiado de outro app ou uma imagem, que entra como anexo na
  conversa. Copiar/recortar texto selecionado também funciona.
- **Um APK só para 32 e 64 bits** (`armeabi-v7a` + `arm64-v8a`): o
  Android escolhe automaticamente as bibliotecas certas para o seu
  aparelho. Não precisa saber a arquitetura do seu celular.
- **Entrada direta**: toque no ícone (logo do OpenCode), tela de
  carregamento com a logo e você já está na interface.
- Respeita as barras do sistema (notificação, gestos/navegação e
  recorte da câmera) e o teclado virtual, sem conteúdo escondido atrás
  delas.

## Requisitos

- Android 8.0 ou mais novo (API 26+), aparelho ARM 32 ou 64 bits.
- Cerca de **232 MiB** de espaço para o download do APK, mais o espaço
  dos dados do app.
- Internet para falar com os provedores de modelo que você usar.

## Instalação

1. Na página de **Releases** deste repositório, baixe
   `opencode-android-1.0.apk`.
2. (Opcional, recomendado) Confira a integridade do arquivo comparando
   o hash dele com o publicado em `SHA256SUMS.txt`, na mesma Release.
3. Abra o arquivo baixado no celular e confirme a instalação. Como o
   APK é distribuído fora da Play Store, o Android pode pedir permissão
   para instalar apps da fonte que você usou para baixar (navegador,
   gerenciador de arquivos etc.) — autorize apenas para essa instalação.
4. Abra o **Opencode Android**, faça login/configure seu provedor e
   comece a conversar. Os modelos gratuitos ficam no grupo
   *OpenCode Free* do seletor de modelos.

> Se você usou alguma versão anterior de teste com outro nome de pacote,
> esta versão instala como um app novo: o login não migra
> automaticamente. Depois de validar a 1.0, pode desinstalar a antiga.

## Limitações atuais (honestas)

Esta é a primeira versão pública do porte; parte do projeto desktop
ainda está em desenvolvimento no Android:

- **Terminal, git e ferramentas de arquivos** ainda não têm paridade
  completa com o desktop.
- **Modos de conexão Infinite completos** (Auto, modos nomeados, Change
  IP, auto-rotate) estão em desenvolvimento: a barra já está na
  interface, mas os túneis ainda não foram validados de ponta a ponta
  no Android.
- As **ferramentas `rune`** do agente estão temporariamente desativadas
  no Android, aguardando reativação gradual e testada.
- Notificações avançadas, ditado por voz, navegador embutido, prévia de
  documentos e atualização dentro do app ainda não foram portados.
- O APK da versão 1.0 é assinado com **chave de desenvolvimento**. Isso
  não afeta o uso, mas uma futura troca para chave de lançamento pode
  exigir desinstalar e reinstalar o app.
- Aparelhos 32 bits são necessariamente mais antigos e lentos: espere
  uma primeira abertura mais demorada e memória mais apertada.

## Segurança

- O servidor interno do app escuta **somente dentro do aparelho**
  (loopback), em porta temporária, e exige uma senha forte gerada no
  próprio aparelho a cada abertura — ela nunca é salva em disco nem
  exibida. Outros apps e a rede local não conseguem acessá-lo sem essa
  senha.
- Suas credenciais de provedores ficam no armazenamento privado do app,
  sem backup em nuvem nem transferência para outro aparelho.
- Permissões mínimas: internet, estado da rede, serviço em primeiro
  plano e notificações. Nada além disso.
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
incluídos no APK (como o runtime Node.js da versão 32 bits e suas
bibliotecas) mantêm suas próprias licenças.

## Créditos

- **[Allan Bandeira](https://github.com/AllanBandeira91)** — porte para
  Android: adaptação da interface e do servidor para rodar no celular,
  APK universal 32+64 bits, ajustes de toque/teclado/colar e esta
  publicação.
- **Equipe do [OpenCode](https://opencode.ai)** — o projeto original, o
  agente e os modelos que tornam tudo isso possível.
- **Equipe do [OpenCode Infinite](https://gitlab.com/jekooo/opencode-infinite)**
  (jekooo e contribuidores) — o projeto base deste porte, incluindo a
  interface Rune e os recursos Infinite.

Obrigado também a todos os projetos open source dos quais este app
depende.
