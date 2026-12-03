# 0005 — `jsonb` em vez de `text[]` para colunas de array via `JdbcClient`

- **Status:** Aceita
- **Data:** 2026-12-01
- **Contexto:** M3 (Humano e eventos) — `feature/channel-webhook-subscriptions-api`

## Contexto

`webhook_subscriptions.event_types` precisa guardar uma lista de tipos
de evento (ex. `["handoff.requested", "message.received"]`) por
assinatura. A escolha óbvia de tipo seria um array nativo do Postgres
(`text[]`), já usado em `api_keys.scopes`/`api_keys.bot_ids` desde M1.

Mas `ApiKeyRepositoryTest` já tinha exposto a fricção real desse
caminho: o Spring `JdbcClient` (usado em todo o projeto desde M1,
AGENTS.md) não tem uma forma direta de ligar um `String[]` Java a uma
coluna `text[]` — é preciso descer para `Connection.createArrayOf(...)`
manualmente, fora da API simples de `.param()`.

## Decisão

Colunas de array novas usam `jsonb` em vez de `text[]` quando o acesso
é só por `JdbcClient` (sem precisar de operadores de array do SQL, como
`@>` ou `ANY`). `webhook_subscriptions.event_types` é `jsonb`,
serializado/desserializado com Jackson na borda do adapter — mesmo
padrão já usado por `outbox_events.payload` e `idempotency_keys.response`.

`api_keys.scopes`/`bot_ids` continuam `text[]` (não foram migrados) —
essa decisão vale para colunas **novas**, não retroage sobre o que já
funciona com `Connection.createArrayOf`.

## Motivo

- Alternativa descartada: manter `text[]` e aceitar
  `Connection.createArrayOf` em todo lugar novo que precisasse de um
  array — mais código de acesso a dados por coluna, pela mesma
  capacidade que `jsonb` já dá de graça via `.param(String)`.
- Alternativa descartada: uma tabela de junção
  (`webhook_subscription_event_types`) — normalização correta, mas sem
  necessidade real aqui (nenhuma consulta precisa filtrar por um
  `event_type` específico via SQL; o filtro é feito em memória pelo
  `WebhookDeliveryJob` ao decidir pra quem entregar).

## Consequências

- Perde-se a capacidade de filtrar por `event_types @> '{"x"}'`
  diretamente em SQL — aceitável hoje porque `WebhookDeliveryJob` já
  varre as assinaturas de um bot em memória, não via query filtrada.
  Se o volume de assinaturas por bot crescer a ponto de isso importar,
  é o gatilho para reavaliar (índice GIN em jsonb, ou normalizar).
- Qualquer coluna de array nova neste projeto deveria, por padrão,
  seguir `jsonb` — `text[]` só seria justificado por uma necessidade
  real de operador de array em SQL que `jsonb` não cubra bem.
