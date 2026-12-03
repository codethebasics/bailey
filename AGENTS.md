# AGENTS.md — Atendente Kit

Contexto para agentes de IA trabalhando neste repositório. A arquitetura completa está em `docs/ARCHITECTURE.md`. Leia antes de qualquer mudança estrutural.

## O que é

Componente reutilizável de atendimento conversacional com IA (foco inicial: WhatsApp). Funciona de três formas:

1. **Canal**: recebe webhooks do WhatsApp (Cloud API ou Evolution) e responde diretamente.
2. **Cérebro**: qualquer sistema com API key (n8n, Make, CRM, backend próprio) envia uma mensagem canônica para `POST /v1/messages` e recebe a resposta (síncrona ou por callback).
3. **Eventos**: emite webhooks assinados (`handoff.requested`, `lead.qualified`, `kb.miss`...) para integrações reagirem sem acoplamento.

Não é SaaS: cada cliente recebe uma instância própria. O código suporta vários bots por instância (`botId`). Um bot é configuração (persona, base de conhecimento, horário, transbordo, ferramentas), não código.

## Arquitetura em uma frase

Hexagonal, garantida por módulos Maven: `atendente-core` (Java puro: domínio + pipeline + portas) não tem Spring no classpath; `atendente-adapters` implementa as portas com Spring, Spring AI e bibliotecas de infraestrutura; `atendente-app` (Spring Boot) compõe tudo, expõe a API e roda os jobs.

Pipeline de cada mensagem: ingest (idempotência) → buffer/debounce → mídia (áudio/imagem) → políticas determinísticas (estado, horário, opt-out) → agente (LLM + base de conhecimento + ferramentas) → guardrails → dispatcher (resposta, transbordo, eventos via outbox).

## Stack

Java 25, Spring Boot 4.x, Spring AI 2.x (somente em `atendente-adapters`), Spring Web MVC com virtual threads, Spring Security, PostgreSQL + pgvector, `JdbcClient`/Spring Data JDBC, Flyway, db-scheduler, Resilience4j, Logback (JSON), Micrometer/Actuator, JUnit 5, AssertJ, Testcontainers, WireMock, ArchUnit, Maven multi-módulo, Docker.

## Comandos

- Build e testes: `./mvnw verify` (Windows: `mvnw.cmd verify`)
- Só o core (rápido): `./mvnw -pl atendente-core test`
- Rodar a aplicação: `./mvnw -pl atendente-app spring-boot:run` (requer Postgres do `docker/docker-compose.yml`)
- Banco local: `docker compose -f docker/docker-compose.yml up -d postgres`
- Testes com IA real (manual): `./mvnw verify -Plive`

## Regras obrigatórias

1. **`atendente-core` depende apenas do JDK e do JSpecify.** Nada de Spring, Spring AI, Jackson, JDBC, HTTP client ou SDKs. Precisa de algo externo? Crie ou use uma porta em `core/port`.
2. **Serviços do core não têm anotações Spring.** Eles são instanciados como `@Bean` em `atendente-app/config`.
3. **Nenhum tipo específico de canal ou provedor entra no core.** Payloads do WhatsApp, da Evolution ou classes do Spring AI são traduzidos para os tipos canônicos (`InboundMessage`, `ReplyPart`, `DomainEvent`) dentro do adaptador.
4. **Spring AI fica atrás do `LlmPort`, `KnowledgePort`, `SpeechToTextPort` e `VisionPort`.** O loop de ferramentas e o RAG em modo estrito são orquestrados pelo core, não por advisors do Spring AI.
5. **Validação em toda borda**: Bean Validation nos DTOs da API, JSON Schema nas ferramentas e na saída do LLM, invariantes nos construtores compactos dos records do core.
6. **DTOs da API ficam em `atendente-app/web`** e são convertidos para tipos do core. DTO não entra no core; entidade do core não sai direto na API.
7. **Idempotência**: toda entrada tem chave de idempotência; toda saída assíncrona passa pelo outbox na mesma transação. Não envie webhooks nem mensagens fora do outbox.
8. **A IA não inventa fatos**: no modo estrito, sem trecho relevante na base de conhecimento, o bot diz que não sabe, oferece transbordo e emite `kb.miss`. Não enfraqueça essa regra.
9. **Em `HUMAN_ACTIVE`, o bot nunca responde.**
10. **Ações sensíveis de ferramentas** (agendar, cancelar, cobrar) exigem confirmação explícita do usuário.
11. **Segredos** só por variável de ambiente ou `secret_ref`. Nunca em código, fixture, log, `application.yml` versionado ou configuração persistida.
12. **PII mascarada nos logs** (telefone, CPF, e-mail). Use SLF4J com MDC (`traceId`, `botId`, `conversationId`); no core, `System.Logger`. Nunca `System.out`.
13. **Mudanças de schema só por migração Flyway.** `initialize-schema` do PgVectorStore fica desligado.
14. **Sem Lombok.** Use `record`s e `sealed interface`s.
15. **Não adicione dependências** sem justificar no commit. Prefira o que já está na stack e nos BOMs.

## Como adicionar um adaptador

1. Implemente a porta em `atendente-adapters/src/main/java/br/atendentekit/adapters/<tipo>/<nome>/`.
2. Faça o adaptador passar na suíte de contrato da porta (`atendente-test-support`).
3. Para canais: adicione fixtures reais de webhook em `src/test/resources/fixtures/` e testes de `parseWebhook`, `verifyWebhook` e `send` (degradando para texto o que o canal não suporta), com WireMock para a API externa.
4. Registre o `@Bean` em `atendente-app/config`, selecionado por propriedade (`@ConditionalOnProperty`).
5. Atualize a tabela de adaptadores em `docs/ARCHITECTURE.md`.

## Testes

- **TDD**: para código novo no core (casos de uso, políticas, pipeline), escreva o teste antes da implementação — vermelho, verde, refatora. Portas e adaptadores que exigem integração real (Postgres, provedor de IA) podem ter o teste de contrato escrito primeiro e a implementação logo depois, quando o ciclo red/green por commit não for praticável.
- Core: JUnit 5 + AssertJ com fakes (sem Spring, sem rede, sem banco).
- Adaptadores de persistência: Testcontainers com a imagem `pgvector/pgvector`.
- Conversas: golden tests em YAML usando `FakeLlm`.
- Arquitetura: ArchUnit no `atendente-app`.
- Nenhum teste padrão chama provedor de IA real; o perfil `-Plive` é manual.
- Toda funcionalidade nova vem com teste. Todo bug corrigido vem com teste que o reproduz.

## Convenções

- Pacote base: `br.atendentekit`.
- Código, identificadores e commits em inglês. Mensagens ao usuário final, documentação e configs de bot em português (pt-BR).
- JSON da API em `snake_case`; Java em `camelCase`.
- Ids com tipo próprio (`BotId`, `ConversationId`), não `String` solta.
- Exceções tipadas (`TransientException`, `PermanentException`, `ValidationException`) para orientar retentativas.
- Datas: `Instant` em UTC no banco e no domínio; fuso do bot só na camada de políticas, com `Clock` injetado.
- Decisões de arquitetura relevantes viram ADR em `docs/adr/NNNN-titulo.md`.

## Roadmap (estado atual: M1, M2, M3 e M4 entregues — tags `m1-cerebro`, `m2-whatsapp`, `m3-humano-eventos`, `m4-acoes`; M5 ainda não iniciado)

- **M1 Cérebro** (entregue): core, canal `http` síncrono, 1 provedor de LLM, memória, base de conhecimento (pgvector, modo estrito), API keys, logs.
- **M2 WhatsApp** (entregue): adapters Cloud API e Evolution, buffer/debounce real (Scheduler do db-scheduler), áudio/imagem (STT/Vision), janela de 24 h e templates.
- **M3 Humano e eventos** (entregue): transbordo real (`HANDOFF_PENDING`/release/close, timeout) com três adapters (webhook, whatsapp-notify, Chatwoot), eventos de integração (outbox → `webhook_subscriptions` → `webhook_deliveries` com HMAC e backoff), API manual de transbordo, modo `callback` de `/v1/messages` (com debounce de verdade).
- **M4 Ações** (entregue): confirmação determinística de ações sensíveis (Políticas, não o LLM), chamada de ferramentas ativada nos dois `LlmPort` (saída estruturada, não tool-calling nativo), `http-tool` genérica, ferramenta nativa `collect_lead`, segundo provedor de LLM (OpenAI) com fallback, auditoria de execução (`tool_calls`) e configuração de ferramentas por bot.
- **M5 Operação**: administração da base, métricas, retenção/LGPD, alertas, compose de produção.

Ao implementar, não antecipe marcos futuros. Entregue o marco atual completo e testado, deixando as portas prontas para os próximos.
