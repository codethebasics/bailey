# 0003 — `MediaRef.downloadAuthorization` genérico, não específico de canal

- **Status:** Aceita
- **Data:** 2026-12-01
- **Contexto:** M2 (WhatsApp) — `feature/adapter-stt-openai`

## Contexto

`SpeechToTextPort`/`VisionPort` (core) resolvem áudio/imagem a partir de
um `MediaRef`, que pode trazer os bytes prontos (`data`) ou só uma
referência (`url`). Para o WhatsApp Cloud API, a referência de mídia é
sempre o endpoint de consulta da Graph API a partir do `id` opaco da
mensagem (`{graphBaseUrl}/{apiVersion}/{mediaId}`) — e tanto esse lookup
quanto a URL temporária que ele devolve exigem o access token do
WhatsApp para download (não é uma URL pública).

Sem alguma forma de carregar essa credencial, `OpenAiSpeechToTextPort`/
`AnthropicVisionPort` (que fazem um `GET` simples em `media.url()`) não
teriam como baixar o conteúdo — e esses adapters não deveriam precisar
saber nada sobre WhatsApp para funcionar.

## Decisão

`MediaRef` ganhou um campo `@Nullable String downloadAuthorization`:
valor pronto para o header HTTP `Authorization` (ex. `"Bearer xxx"`),
preenchido por quem cria a referência (o `ChannelPort` de origem) quando
a URL exige autenticação. `OpenAiSpeechToTextPort`/`AnthropicVisionPort`
anexam esse valor ao fazer o `GET`, sem saber de onde ele veio.
`WhatsAppCloudChannelAdapter` preenche com `"Bearer " + accessToken`;
`HttpChannelAdapter`/`EvolutionChannelAdapter` (que não usam `url` para
mídia — Evolution só aceita mídia com base64 já inline, ver limitação
documentada em `feature/adapter-channel-evolution`) deixam `null`.

## Motivo

- Alternativa descartada: um mecanismo específico de WhatsApp (ex. um
  segundo port "resolvedor de mídia por canal") — mais código para o
  mesmo resultado, e quebraria a promessa de `ChannelPort` ser
  completamente intercambiável para o resto do pipeline.
- Um campo genérico no domínio (`MediaRef`, não um tipo por canal)
  mantém `MediaProcessing`/`SpeechToTextPort`/`VisionPort` cegos a qual
  canal originou a mensagem — a mesma garantia que `feature/adapter-channel-evolution`
  comprovou para o resto do contrato `ChannelPort`.

## Consequências

- Qualquer canal futuro cuja mídia exija autenticação por header usa o
  mesmo campo, sem mudar o core.
- Limitação conhecida, documentada no checklist (Histórico de
  `feature/pipeline-buffer-scheduler-real`): `downloadAuthorization` não
  é persistido na tabela `messages` (só `media_url`/`media_mime_type`).
  Uma mensagem de mídia que peça autenticação e caia no buffer perde essa
  informação ao ser relida por `findPendingInboundMessages` — ainda sem
  solução; se isso vier a importar na prática (WhatsApp real com
  áudio/imagem demorando para ser respondido), é o gatilho para resolver.
