# 0001 — Busca vetorial pura na base de conhecimento do M1

- **Status:** Aceita
- **Data:** 2026-11-30
- **Contexto:** M1 (Cérebro) entregue

## Contexto

`ARCHITECTURE.md` seção 24 listava como decisão em aberto: "busca
híbrida (vetorial + full-text) já no M1 ou só depois". Com o marco M1
entregue, o `KnowledgePort` tem uma única implementação
(`PgVectorKnowledgePort`, sobre o `PgVectorStore` do Spring AI), que faz
busca puramente por similaridade de embedding — sem componente de
full-text (ex. `tsvector`/`ts_rank` do Postgres) combinado ao resultado.

## Decisão

M1 entrega busca vetorial pura. Busca híbrida não entra neste marco.

## Motivo

- M1 é definido (`AGENTS.md`, roadmap) como "core, canal `http` síncrono,
  1 provedor de LLM, memória, base de conhecimento (pgvector, modo
  estrito), API keys, logs" — nada ali pede ranking combinado.
- O modo estrito (`GuardrailLimits`/`strictKnowledge`) já corta a maior
  parte do risco de resposta sem evidência: sem nenhum trecho de KB
  acima do score mínimo, o `Agent` desvia direto para handoff
  (`AgentResult.KnowledgeMiss`), sem nunca chamar o LLM. Busca híbrida
  resolveria um problema mais sutil (recall em consultas com termos
  exatos — nomes próprios, códigos de produto — que a busca vetorial
  pura erra por similaridade semântica fraca), que ainda não apareceu
  como necessidade real em nenhum caso de uso atendido até agora.
- Adicionar full-text agora exigiria: nova coluna indexada
  (`tsvector`), uma estratégia de combinação de score (RRF ou peso
  fixo), e um jeito de testar isso sem inventar cenários sintéticos —
  nenhum dado real do primeiro cliente ainda para calibrar.

## Consequências

- `KnowledgePort.search` continua recebendo só `topK`/`minScore`
  (porte da interface de M1), sem parâmetro de estratégia de busca.
- Se um cliente real do M1 apresentar recall ruim em consultas com
  termos exatos (ex. "produto X-200"), isso é o gatilho concreto para
  reabrir esta decisão — não antes disso.
- Quando reabrir: provavelmente M2+ (depende de ter casos reais para
  calibrar o peso entre os dois rankings), e exigiria migração Flyway
  nova para a coluna `tsvector` em `vector_store`/`kb_documents`.
