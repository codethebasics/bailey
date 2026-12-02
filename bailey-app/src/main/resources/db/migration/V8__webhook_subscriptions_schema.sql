-- Assinaturas de webhook de integracao (ARCHITECTURE.md secao 9/15, M3):
-- quem assina recebe os DomainEvent do outbox cujo event_type esteja em
-- event_types. Escopo desta migracao/item: so a tabela e o endpoint de
-- cadastro (POST /v1/webhooks/subscriptions) - o job que de fato entrega
-- (webhook_deliveries, HMAC, retentativas) e um item separado - ver
-- docs/IMPLEMENTATION_CHECKLIST.md.
--
-- event_types em jsonb (nao text[]): evita a friccao de bind de array
-- Postgres via JdbcClient (confirmado em ApiKeyRepositoryTest - precisa de
-- Connection.createArrayOf, no acesso direto ao JdbcClient), mesmo padrao
-- ja usado para dados estruturados nesta base (outbox_events.payload,
-- idempotency_keys.response).
CREATE TABLE webhook_subscriptions (
    id          uuid PRIMARY KEY,
    bot_id      text NOT NULL REFERENCES bots(id),
    url         text NOT NULL,
    secret      text NOT NULL,
    event_types jsonb NOT NULL,
    created_at  timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX idx_webhook_subscriptions_bot_id ON webhook_subscriptions (bot_id);
