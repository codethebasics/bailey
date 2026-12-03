# 0010 — Métricas e alertas cobrem só os pontos com um ponto de substituição (decorator)

- **Status:** Aceita
- **Data:** 2026-12-03
- **Contexto:** M5 (Operação) — `feature/app-business-metrics`, `feature/app-alert-triggers`

## Contexto

ARCHITECTURE.md (seção 17) pede métricas de negócio ("mensagens por
período, taxa de resolução, taxa de transbordo, `kb.miss`, latência do
`Agent`, falhas por adaptador") e um `AlertPort` para "falhas
recorrentes, como token do WhatsApp expirado ou provedor de IA fora".
Nenhum dos dois pontos tem um mecanismo único e óbvio: o core expõe
`EventPublisher`/`ToolPort`/`LlmPort` como interfaces (pontos de
substituição via decorator, já usados por `AuditingToolPort`/
`FallbackLlmPort`), mas `Agent`/`HandleInboundMessage`/`Dispatcher` são
classes concretas `final`, sem interface — não há onde decorar para
medir latência por passo do pipeline ou detectar "falha de adaptador"
de forma genérica.

## Decisão

Métricas (`MetricsEventPublisher`) e alertas (`AlertPort` injetado em
`WebhookDeliveryJob`/`FallbackLlmPort`) cobrem só os pontos que já têm
um ponto de substituição de verdade hoje:

- **Métricas:** um contador Micrometer por `DomainEvent` publicado
  (`bailey.events{type,bot_id}`) — cobre mensagens por período, taxa de
  transbordo (`handoff.requested`) e `kb.miss` de graça, sem instrumentar
  nada dentro do core.
- **Alertas:** `WebhookDeliveryJob` (DLQ, entrega esgotou as tentativas)
  e `FallbackLlmPort` (os dois provedores de LLM falharam) — os únicos
  dois adaptadores já concretos que têm um "esgotamento" bem definido.

**Fora de escopo, deliberadamente:**

- Latência por passo do pipeline (`Agent`, `Dispatcher`): exigiria dar a
  essas classes uma interface só para poder decorar, ou instrumentar
  Micrometer dentro do core (proibido, AGENTS.md regra 1). Nenhum caso
  real pedindo essa granularidade ainda.
- "Falhas por adaptador" de forma genérica: não há um conceito único de
  "adaptador" que generalize `ChannelPort`/`HandoffPort`/`ToolPort`/
  `LlmPort` com uma falha "igual" entre eles — cada um já loga sua
  própria falha onde ocorre.
- Detecção de "token do WhatsApp expirado": nenhum adaptador de canal
  distingue hoje esse erro de qualquer outro HTTP 4xx/5xx do provedor —
  exigiria inspecionar o corpo da resposta de erro do WhatsApp Cloud
  API, não feito ainda.

## Motivo

- Alternativa descartada: dar a `Agent`/`Dispatcher`/`HandleInboundMessage`
  uma interface só para ganhar um ponto de decoração — rejeitada por ser
  um refactor maior do core só para instrumentação, sem um caso de uso
  concreto pedindo a métrica (AGENTS.md regra 15: sem dependência/mudança
  nova sem justificativa).
- Alternativa descartada: alertar em qualquer exceção não tratada em
  qualquer adaptador via um `try/catch` genérico — rejeitada por
  misturar erros esperados (ex. HTTP 4xx de validação) com falhas de
  verdade, gerando ruído.

## Consequências

- Observabilidade de negócio (M5) é satisfeita pelos eventos já
  existentes, não por instrumentação nova — qualquer `DomainEvent` novo
  automaticamente ganha sua métrica, sem tocar `MetricsEventPublisher`.
- Se um caso real pedir latência por passo ou alerta de token expirado,
  a solução provavelmente começa revisitando esta decisão (dar uma
  interface a `Agent`/`Dispatcher`, ou inspecionar o corpo de erro do
  WhatsApp), não estendendo os pontos atuais.
