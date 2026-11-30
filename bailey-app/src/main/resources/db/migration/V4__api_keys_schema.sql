-- api_keys (ARCHITECTURE.md secoes 9 e 15): autenticacao do /v1/messages via
-- "Authorization: Bearer <api_key>". Chave nunca e armazenada em texto puro,
-- so key_hash. scopes e bot_ids ficam como text[] em vez de tabelas de
-- junção porque M1 e single-tenant (um bot por instancia, ver
-- feature/bot-config-m1) - FK em array nao e suportada pelo Postgres, e a
-- validacao de que bot_ids/scopes referenciam valores conhecidos fica por
-- conta do adapter (feature/security-api-key), nao do schema.

CREATE TABLE api_keys (
    id            uuid PRIMARY KEY,
    name          text NOT NULL,
    key_hash      text NOT NULL UNIQUE,
    scopes        text[] NOT NULL,
    bot_ids       text[] NOT NULL,
    created_at    timestamptz NOT NULL DEFAULT now(),
    last_used_at  timestamptz,
    revoked_at    timestamptz
);
