# 0006 — Modo `callback`: `callback_url` por requisição, segredo por instância

- **Status:** Aceita
- **Data:** 2026-12-02
- **Contexto:** M3 (Humano e eventos) — `feature/channel-brain-callback-mode` e seu addendum de debounce

## Contexto

`ARCHITECTURE.md` seção 9 já definia o contrato básico do modo
`callback` de `POST /v1/messages` (devolve `202` na hora, entrega o
`OutboundReply` depois via `POST` assinado para `callback_url`,
"Debounce disponível"), mas não detalhava três decisões que
precisaram ser tomadas ao implementar:

1. De onde vem `callback_url` — por chamada, ou configurado uma vez
   por bot/instância?
2. O segredo usado para assinar (`X-Bailey-Signature`) é por chamada,
   por assinatura cadastrada (como em `webhook_subscriptions`), ou
   único?
3. O que acontece se a entrega falhar?

Isso ficou mais visível quando uma auditoria da documentação (ao
revisar o Histórico de implementação) encontrou uma divergência real:
apesar do "Debounce disponível" já escrito, `CallbackNotifier.deliverAsync`
chamava o pipeline sempre com `bufferingEnabled=false` — decisões
`Continue` nunca esperavam o `Buffer` combinar mensagens próximas. Essa
lacuna também expôs que `InboundMessage.metadata()` (onde `callback_url`
viaja) não sobrevive à passagem pelo buffer/debounce.

## Decisão

- `callback_url` vem **por requisição** (campo no envelope de
  `POST /v1/messages`), não de uma configuração do `BotConfig` — cada
  chamada pode apontar para um destino diferente (ex. múltiplos
  workflows n8n do mesmo integrador), mesmo modelo de "quem chama
  decide" já usado por `reply_mode`.
- O segredo de assinatura é **único por instância**
  (`bailey.channel.callback.secret`), não um segredo por
  chamada/assinatura como em `webhook_subscriptions` — não há cadastro
  de "quem assina o quê" para o modo cérebro: é sempre o mesmo
  integrador chamando `/v1/messages` com a mesma API key.
- **Sem retentativa nem persistência** (ao contrário de
  `webhook_deliveries`): se a entrega falhar, só loga. Quem chamou já
  recebeu `202` e não há outro canal para avisar da falha.
- O debounce prometido pela seção 9 é implementado de verdade: quando
  a decisão de `Policies` é `Continue` e o buffer está habilitado, o
  `callback_url` é persistido numa coluna dedicada
  (`conversations.pending_callback_url`, `V10__conversations_pending_callback_url.sql`)
  — não uma solução genérica para `InboundMessage.metadata()`, porque
  nenhuma outra metadata precisa sobreviver a essa fronteira hoje — e
  consultado por `ProcessBufferedTurnHandler` quando o turno combinado
  termina, entregando a resposta final via
  `CallbackNotifier.deliverComputedReply` em vez do `ChannelPort.send()`
  de sempre.

## Motivo

- Alternativa descartada para o segredo: um segredo por chamada (o
  integrador manda o seu) — exigiria um cadastro de credenciais que
  não existe hoje para o modo cérebro (diferente de
  `webhook_subscriptions`, que já tem uma tabela para isso). Um segredo
  único por instância é suficiente porque o único consumidor esperado
  de `/v1/messages` com `reply_mode=callback` é o integrador que já
  detém a API key.
- Alternativa descartada para a metadata: persistir
  `InboundMessage.metadata()` inteira ao atravessar o buffer — resolveria
  este caso e o gap já conhecido de `downloadAuthorization` (ver ADR
  0003), mas é mudança maior (afeta `PostgresConversationStore.appendMessage`/`mapPendingMessage`)
  sem necessidade real além deste caso específico; revisar se mais
  metadata precisar sobreviver a essa fronteira.

## Consequências

- Perder a entrega de um callback (falha de rede, endpoint fora do ar)
  é silenciosa para o Bailey — só visível em log. Se isso vier a
  importar na prática, é o gatilho para dar a este modo o mesmo
  tratamento do outbox (`webhook_deliveries`: persistência + backoff).
- `pending_callback_url` é lido-e-limpo uma única vez
  (`ConversationStore#takePendingCallbackUrl`) — uma conversa só pode
  ter um callback pendente por vez; duas chamadas de `reply_mode=callback`
  com `callback_url` diferentes para a mesma conversa dentro da mesma
  janela de debounce fariam a segunda sobrescrever a primeira (quem
  chamou por último é quem recebe a resposta combinada). Sem caso real
  conhecido disso ainda.
