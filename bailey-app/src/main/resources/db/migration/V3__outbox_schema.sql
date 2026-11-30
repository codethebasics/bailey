-- Outbox transacional (AGENTS.md regra 7: toda saida assincrona passa pelo
-- outbox na mesma transacao; nunca enviar webhook/mensagem fora dele).
-- Escopo desta migracao/adapter: so a escrita (EventPublisher). O job que
-- le status='pending' e entrega webhooks (com HMAC, retentativas,
-- webhook_subscriptions/webhook_deliveries) e M3 - ver
-- docs/IMPLEMENTATION_CHECKLIST.md.

CREATE TABLE outbox_events (
    id              uuid PRIMARY KEY,
    event_type      text NOT NULL,
    occurred_at     timestamptz NOT NULL,
    bot_id          text NOT NULL REFERENCES bots(id),
    conversation_id uuid NOT NULL REFERENCES conversations(id),
    payload         jsonb NOT NULL,
    status          text NOT NULL DEFAULT 'pending',
    attempts        integer NOT NULL DEFAULT 0,
    last_error      text,
    created_at      timestamptz NOT NULL DEFAULT now(),
    delivered_at    timestamptz
);

CREATE INDEX idx_outbox_events_status ON outbox_events (status);
