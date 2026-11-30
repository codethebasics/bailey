-- Esquema inicial (ARCHITECTURE.md secao 15), escopo desta migracao: as 5
-- tabelas que ConversationStore precisa (bots, contacts, conversations,
-- messages, idempotency_keys). api_keys, vector_store, outbox_events,
-- handoffs, tool_calls etc. entram em migracoes futuras, junto do adapter
-- que as consome (ver docs/IMPLEMENTATION_CHECKLIST.md).

CREATE TABLE bots (
    id          text PRIMARY KEY,
    name        text NOT NULL,
    config      jsonb NOT NULL DEFAULT '{}'::jsonb,
    created_at  timestamptz NOT NULL DEFAULT now(),
    updated_at  timestamptz NOT NULL DEFAULT now()
);

-- Um contato e a mesma pessoa fisica (numero de WhatsApp) independente de
-- qual bot da instancia esta conversando com ela; id == identificador
-- externo do canal (ContactId espelha isso no core).
CREATE TABLE contacts (
    id          text PRIMARY KEY,
    external_id text NOT NULL,
    phone       text,
    name        text,
    opted_out   boolean NOT NULL DEFAULT false,
    created_at  timestamptz NOT NULL DEFAULT now(),
    updated_at  timestamptz NOT NULL DEFAULT now()
);

-- No maximo uma conversa ativa por (bot, contato); reabrir depois de
-- CLOSED reaproveita a mesma linha (ARCHITECTURE.md secao 11).
CREATE TABLE conversations (
    id                  uuid PRIMARY KEY,
    bot_id              text NOT NULL REFERENCES bots(id),
    contact_id          text NOT NULL REFERENCES contacts(id),
    state               text NOT NULL,
    version             bigint NOT NULL DEFAULT 0,
    summary             text,
    assigned_department text,
    created_at          timestamptz NOT NULL DEFAULT now(),
    updated_at          timestamptz NOT NULL DEFAULT now(),
    UNIQUE (bot_id, contact_id)
);

CREATE TABLE messages (
    id              uuid PRIMARY KEY,
    conversation_id uuid NOT NULL REFERENCES conversations(id),
    direction       text NOT NULL,
    type            text NOT NULL,
    content         text,
    media_url       text,
    media_mime_type text,
    external_id     text,
    trace_id        text NOT NULL,
    created_at      timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX idx_messages_conversation_id ON messages (conversation_id);
CREATE INDEX idx_conversations_bot_id ON conversations (bot_id);

-- Chave de idempotencia: botId + source.kind + messageId (Ingest).
CREATE TABLE idempotency_keys (
    bot_id      text NOT NULL REFERENCES bots(id),
    source_kind text NOT NULL,
    message_id  text NOT NULL,
    response    jsonb NOT NULL,
    created_at  timestamptz NOT NULL DEFAULT now(),
    expires_at  timestamptz,
    PRIMARY KEY (bot_id, source_kind, message_id)
);
