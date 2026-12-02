-- Tentativas de entrega de um outbox_event a uma webhook_subscription
-- (ARCHITECTURE.md secao 15, M3, feature/adapter-webhook-delivery).
-- Uma linha por (evento, assinatura) - nao reentrega o mesmo evento pra
-- mesma assinatura duas vezes (UNIQUE), mesmo que o fan-out rode de novo.
-- status: 'pending' (ainda nao entregue/aguardando o proximo attempt),
-- 'delivered' (entregue com sucesso), 'dead' (esgotou as retentativas - DLQ).
CREATE TABLE webhook_deliveries (
    id              uuid PRIMARY KEY,
    event_id        uuid NOT NULL REFERENCES outbox_events(id),
    subscription_id uuid NOT NULL REFERENCES webhook_subscriptions(id),
    status          text NOT NULL DEFAULT 'pending',
    attempts        integer NOT NULL DEFAULT 0,
    next_attempt_at timestamptz NOT NULL DEFAULT now(),
    last_error      text,
    created_at      timestamptz NOT NULL DEFAULT now(),
    delivered_at    timestamptz,
    UNIQUE (event_id, subscription_id)
);

CREATE INDEX idx_webhook_deliveries_due ON webhook_deliveries (status, next_attempt_at);
