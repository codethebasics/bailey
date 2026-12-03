# 0004 — `HandoffTicket.id()` reaproveita o id externo do adapter

- **Status:** Aceita
- **Data:** 2026-12-01
- **Contexto:** M3 (Humano e eventos) — `feature/adapter-handoff-chatwoot`

## Contexto

`HandoffPort.forwardUserMessage(ticket, message)` precisa saber, numa
mensagem recebida durante um transbordo ativo, para qual conversa do
sistema externo (Chatwoot, uma fila de atendimento, etc.) repassar o
texto. `HandoffTicket` já existe desde `HandoffPort.open(...)` — a
pergunta era onde guardar esse identificador externo sem criar uma
tabela de mapeamento `bailey_conversation_id -> external_id` só para
isso.

## Decisão

`HandoffTicket.id()` não é um UUID aleatório gerado pelo core — é o
próprio identificador que o sistema externo atribuiu ao abrir o
atendimento, devolvido por `HandoffPort.open(...)`. Em
`ChatwootHandoffPort`, por exemplo, `id()` é o `id` da conversa criada
via `POST /api/v1/accounts/{id}/conversations` (um inteiro, convertido
pra string). `WebhookHandoffPort`/`WhatsAppNotifyHandoffPort`, que não
têm uma "conversa" remota para apontar de volta, continuam usando um
UUID gerado localmente — a decisão é por adapter, não um contrato
único de formato.

Isso só é possível porque `HandoffTicket`/`HandoffPort` (core) nunca
impuseram um formato a `id()` — é tratado como opaco em todo o
pipeline, só repassado entre `open` e `forwardUserMessage`.

## Motivo

- Alternativa descartada: uma tabela separada mapeando
  `conversation_id` (ou o UUID interno do ticket) para o id externo —
  mais uma tabela, mais uma escrita transacional, pra guardar uma
  informação que o próprio `HandoffTicket` já é capaz de carregar.
- `ConversationStore.saveHandoffTicket`/`findHandoffTicket` já
  persistem o ticket inteiro (core) — reaproveitar `id()` não exige
  nenhuma mudança de schema além da que já existiria de qualquer jeito.

## Consequências

- Cada adapter decide o que `id()` significa pra ele — documentado
  localmente (javadoc da classe), não num contrato central. Um novo
  adapter que precise rotear mensagens de volta para um sistema externo
  segue o mesmo padrão do Chatwoot; um que só notifica (sem canal de
  resposta) segue o padrão do Webhook/WhatsApp-notify.
- Se um adapter futuro precisar de múltiplos identificadores externos
  (não só um), `id()` como string única não é suficiente — ainda sem
  esse caso real; se aparecer, é o gatilho para revisar.
