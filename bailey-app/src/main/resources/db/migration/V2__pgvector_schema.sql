-- Tabela do PgVectorStore (Spring AI). initialize-schema fica desligado
-- (AGENTS.md regra 13) - esta e a migracao que cria o schema que a
-- biblioteca normalmente criaria sozinha. DDL replicada do que
-- PgVectorStore.builder(...).initializeSchema(true) geraria por padrao:
-- id uuid, content text, metadata json, embedding vector(N), indice HNSW
-- com distancia por cosseno. Dimensao 1536 = embedding da OpenAI
-- (text-embedding-3-small), ja que a Anthropic nao tem API de embeddings
-- propria; spring-ai-starter-model-openai ja e dependencia de bailey-adapters.

CREATE EXTENSION IF NOT EXISTS vector;
CREATE EXTENSION IF NOT EXISTS "uuid-ossp";

CREATE TABLE IF NOT EXISTS vector_store (
    id uuid DEFAULT uuid_generate_v4() PRIMARY KEY,
    content text,
    metadata json,
    embedding vector(1536)
);

CREATE INDEX IF NOT EXISTS spring_ai_vector_index
    ON vector_store USING hnsw (embedding vector_cosine_ops);
