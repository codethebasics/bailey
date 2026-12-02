-- Ticket do transbordo ativo por conversa (ARCHITECTURE.md secao 15) -
-- usado por ConversationStore#findHandoffTicket para HandoffPort#forwardUserMessage
-- saber pra onde rotear mensagens recebidas durante HANDOFF_PENDING/HUMAN_ACTIVE
-- em vez de so silenciar (feature/pipeline-forward-to-handoff). Uma linha
-- por conversa: um novo transbordo sobrescreve o ticket anterior (upsert),
-- nao ha historico de tickets antigos aqui.
CREATE TABLE handoffs (
    conversation_id uuid PRIMARY KEY REFERENCES conversations(id),
    ticket_id       text NOT NULL,
    bot_id          text NOT NULL REFERENCES bots(id),
    department      text,
    created_at      timestamptz NOT NULL DEFAULT now(),
    updated_at      timestamptz NOT NULL DEFAULT now()
);
